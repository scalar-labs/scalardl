package com.scalar.dl.ledger.database.scalardb;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.util.concurrent.Uninterruptibles;
import com.google.inject.Inject;
import com.scalar.db.api.ConditionBuilder;
import com.scalar.db.api.Consistency;
import com.scalar.db.api.DistributedStorage;
import com.scalar.db.api.DistributedStorageAdmin;
import com.scalar.db.api.Get;
import com.scalar.db.api.Put;
import com.scalar.db.api.Result;
import com.scalar.db.api.TableMetadata;
import com.scalar.db.common.CoreError;
import com.scalar.db.exception.storage.ExecutionException;
import com.scalar.db.exception.storage.NoMutationException;
import com.scalar.db.io.DataType;
import com.scalar.db.io.Key;
import com.scalar.dl.ledger.config.LedgerConfig;
import com.scalar.dl.ledger.error.LedgerError;
import com.scalar.dl.ledger.exception.DatabaseException;
import com.scalar.dl.ledger.exception.LedgerException;
import com.scalar.dl.ledger.namespace.Namespaces;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import javax.annotation.concurrent.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A guard that runs once at startup, before the Ledger starts serving, to reject a configuration
 * change that the Ledger does not support.
 *
 * <p>Direct asset access ({@link LedgerConfig#DIRECT_ASSET_ACCESS_ENABLED}) cannot be disabled once
 * it has been enabled: while it is enabled, the Ledger does not maintain the {@code asset_metadata}
 * table, so the Ledger would read stale or missing asset metadata after disabling it. To detect
 * such a change, the Ledger records in the {@code config} table of the default namespace that it
 * has run with direct asset access enabled, and refuses to start when the configuration disables it
 * after that.
 *
 * <p>The {@code config} table is created by Schema Loader for new installs. For an existing install
 * upgraded without running Schema Loader, this guard creates the table, but only when direct asset
 * access is enabled, so that an install that does not use it issues no DDL at startup.
 */
@ThreadSafe
public class LedgerConfigGuard {
  private static final Logger LOGGER = LoggerFactory.getLogger(LedgerConfigGuard.class);

  @VisibleForTesting static final String TABLE = "config";
  @VisibleForTesting static final String NAME = "name";
  @VisibleForTesting static final String VALUE = "value";
  @VisibleForTesting static final String UPDATED_AT = "updated_at";

  @VisibleForTesting
  static final String DIRECT_ASSET_ACCESS_ENABLED = "direct_asset_access.enabled";

  private static final String TRUE = "true";

  // This schema is mirrored in schema-loader/ledger-schema.json (the "scalar.config" entry), which
  // provisions the table for new installs. Keep the two in sync: createTableIfNotExists() below
  // uses this definition, so a drift would create a different table depending on the provisioning
  // path.
  @VisibleForTesting
  static final TableMetadata TABLE_METADATA =
      TableMetadata.newBuilder()
          .addColumn(NAME, DataType.TEXT)
          .addColumn(VALUE, DataType.TEXT)
          .addColumn(UPDATED_AT, DataType.BIGINT)
          .addPartitionKey(NAME)
          .build();

  // Creating the table is retried when it conflicts with another node starting at the same time.
  // Writing the record is retried when the table that has just been created is not visible yet,
  // which happens in some storages.
  @VisibleForTesting static final int MAX_ATTEMPTS = 8;
  private static final long DEFAULT_SLEEP_BASE_MILLIS = 100L;

  private final LedgerConfig config;
  private final DistributedStorage storage;
  private final DistributedStorageAdmin storageAdmin;
  private final String namespace;
  private final long sleepBaseMillis;

  @Inject
  public LedgerConfigGuard(
      LedgerConfig config,
      DistributedStorage storage,
      DistributedStorageAdmin storageAdmin,
      ScalarNamespaceResolver namespaceResolver) {
    this(config, storage, storageAdmin, namespaceResolver, DEFAULT_SLEEP_BASE_MILLIS);
  }

  @VisibleForTesting
  @SuppressFBWarnings("EI_EXPOSE_REP2")
  LedgerConfigGuard(
      LedgerConfig config,
      DistributedStorage storage,
      DistributedStorageAdmin storageAdmin,
      ScalarNamespaceResolver namespaceResolver,
      long sleepBaseMillis) {
    this.config = checkNotNull(config);
    this.storage = checkNotNull(storage);
    this.storageAdmin = checkNotNull(storageAdmin);
    // The config table is a single global table in the default (base) namespace.
    this.namespace = checkNotNull(namespaceResolver).resolve(Namespaces.DEFAULT);
    this.sleepBaseMillis = sleepBaseMillis;
  }

  /**
   * Checks the configuration against the record in the {@code config} table, and records that
   * direct asset access is enabled if it is enabled for the first time.
   *
   * @throws LedgerException if the configuration disables direct asset access after the Ledger has
   *     run with it enabled
   * @throws DatabaseException if reading or writing the {@code config} table, or creating it, fails
   */
  public void check() {
    boolean enabled = config.isDirectAssetAccessEnabled();
    Optional<Result> recorded = read();

    if (recorded.isPresent() && isTrue(recorded.get())) {
      if (!enabled) {
        throw new LedgerException(
            LedgerError.CONFIG_DISABLING_DIRECT_ASSET_ACCESS_NOT_SUPPORTED,
            LedgerConfig.DIRECT_ASSET_ACCESS_ENABLED,
            Instant.ofEpochMilli(recorded.get().getBigInt(UPDATED_AT)),
            namespace + "." + TABLE);
      }
      return;
    }

    if (enabled) {
      createTableIfNotExists();
      record();
      LOGGER.info(
          "Recorded in the {}.{} table that {} is enabled. It cannot be disabled after this.",
          namespace,
          TABLE,
          LedgerConfig.DIRECT_ASSET_ACCESS_ENABLED);
    }
  }

  private Optional<Result> read() {
    Get get =
        Get.newBuilder()
            .namespace(namespace)
            .table(TABLE)
            .partitionKey(Key.ofText(NAME, DIRECT_ASSET_ACCESS_ENABLED))
            .consistency(Consistency.LINEARIZABLE)
            .build();
    try {
      return storage.get(get);
    } catch (IllegalArgumentException e) {
      if (isTableNotFound(e)) {
        // An install that has never enabled direct asset access might not have the table.
        return Optional.empty();
      }
      throw e;
    } catch (ExecutionException e) {
      throw new DatabaseException(LedgerError.READING_CONFIG_FAILED, e, e.getMessage());
    }
  }

  private void createTableIfNotExists() {
    for (int attempt = 1; ; attempt++) {
      Exception cause;
      try {
        storageAdmin.createTable(namespace, TABLE, TABLE_METADATA, true);
        return;
      } catch (ExecutionException e) {
        cause = e;
      } catch (IllegalArgumentException e) {
        if (!isTableAlreadyExists(e)) {
          throw e;
        }
        cause = e;
      }
      // createTable() with ifNotExists checks the existence and then creates the table, which is
      // not atomic. When another node starting at the same time is creating the table, this node
      // fails with an ExecutionException, or with an IllegalArgumentException saying that the
      // table already exists when the other node has created it between the checks. In the former
      // case, the table might not exist yet because the other node has not finished. So retry
      // until the table exists or this node creates it.
      if (tableExists()) {
        return;
      }
      if (attempt >= MAX_ATTEMPTS) {
        throw new DatabaseException(
            LedgerError.CREATING_CONFIG_TABLE_FAILED, cause, cause.getMessage());
      }
      LOGGER.warn("Creating the {}.{} table failed. Retrying.", namespace, TABLE, cause);
      sleep(attempt);
    }
  }

  private boolean tableExists() {
    try {
      return storageAdmin.tableExists(namespace, TABLE);
    } catch (ExecutionException e) {
      throw new DatabaseException(LedgerError.CREATING_CONFIG_TABLE_FAILED, e, e.getMessage());
    }
  }

  private void sleep(int attempt) {
    Uninterruptibles.sleepUninterruptibly(sleepBaseMillis << (attempt - 1), TimeUnit.MILLISECONDS);
  }

  private void record() {
    Put put =
        Put.newBuilder()
            .namespace(namespace)
            .table(TABLE)
            .partitionKey(Key.ofText(NAME, DIRECT_ASSET_ACCESS_ENABLED))
            .textValue(VALUE, TRUE)
            .bigIntValue(UPDATED_AT, System.currentTimeMillis())
            .consistency(Consistency.LINEARIZABLE)
            .condition(ConditionBuilder.putIfNotExists())
            .build();

    for (int attempt = 1; ; attempt++) {
      try {
        storage.put(put);
        return;
      } catch (NoMutationException e) {
        // Another node starting at the same time has recorded it.
        Optional<Result> recorded = read();
        if (recorded.isPresent() && isTrue(recorded.get())) {
          return;
        }
        throw new DatabaseException(LedgerError.WRITING_CONFIG_FAILED, e, e.getMessage());
      } catch (IllegalArgumentException e) {
        if (!isTableNotFound(e)) {
          throw e;
        }
        if (attempt >= MAX_ATTEMPTS) {
          throw new DatabaseException(LedgerError.WRITING_CONFIG_FAILED, e, e.getMessage());
        }
        LOGGER.warn("The {}.{} table is not visible yet. Retrying.", namespace, TABLE);
        sleep(attempt);
      } catch (ExecutionException e) {
        throw new DatabaseException(LedgerError.WRITING_CONFIG_FAILED, e, e.getMessage());
      }
    }
  }

  private boolean isTrue(Result result) {
    return TRUE.equals(result.getText(VALUE));
  }

  private boolean isTableNotFound(IllegalArgumentException e) {
    return hasErrorCode(e, CoreError.TABLE_NOT_FOUND);
  }

  private boolean isTableAlreadyExists(IllegalArgumentException e) {
    return hasErrorCode(e, CoreError.TABLE_ALREADY_EXISTS);
  }

  private boolean hasErrorCode(IllegalArgumentException e, CoreError error) {
    return e.getMessage() != null && e.getMessage().startsWith(error.buildCode());
  }
}
