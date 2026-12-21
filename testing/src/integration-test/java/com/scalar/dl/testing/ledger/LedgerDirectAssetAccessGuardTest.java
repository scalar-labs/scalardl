package com.scalar.dl.testing.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.scalar.db.api.DistributedStorage;
import com.scalar.db.api.DistributedStorageAdmin;
import com.scalar.db.api.Get;
import com.scalar.db.api.Result;
import com.scalar.db.io.Key;
import com.scalar.db.schemaloader.SchemaLoader;
import com.scalar.db.service.StorageFactory;
import com.scalar.dl.ledger.config.AuthenticationMethod;
import com.scalar.dl.testing.config.TransactionMode;
import com.scalar.dl.testing.container.LedgerContainer;
import com.scalar.dl.testing.container.LedgerTestCluster;
import com.scalar.dl.testing.schema.TestSchemas;
import java.time.Duration;
import java.util.Optional;
import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.ContainerLaunchException;
import org.testcontainers.containers.output.ToStringConsumer;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;

/**
 * Integration test for the startup guard that rejects disabling direct asset access after it has
 * been enabled. Each test starts its own cluster, stops its Ledger, and then starts another Ledger
 * node with a different configuration on the same storage, as an operator would do by changing the
 * configuration and restarting the Ledger.
 */
class LedgerDirectAssetAccessGuardTest {
  private static final Logger logger =
      LoggerFactory.getLogger(LedgerDirectAssetAccessGuardTest.class);

  private static final String DISABLING_NOT_SUPPORTED_CODE = "DL-LEDGER-414012";
  // The default namespace of the Ledger, where the config table lives.
  private static final String NAMESPACE = "scalar";
  private static final String CONFIG_TABLE = "config";
  private static final String NAME = "name";
  private static final String VALUE = "value";
  private static final String DIRECT_ASSET_ACCESS_ENABLED = "direct_asset_access.enabled";

  private LedgerTestCluster cluster;

  private String getLedgerImage() {
    return System.getProperty("scalardl.ledger.image", LedgerContainer.DEFAULT_IMAGE);
  }

  @AfterEach
  void tearDownCluster() {
    if (cluster == null) {
      return;
    }
    try {
      Properties props = cluster.getStorageConfig().getPropertiesForHost();
      SchemaLoader.unload(props, TestSchemas.getLedgerSchema(), true);
    } catch (Exception e) {
      logger.warn("Failed to unload tables", e);
    }
    cluster.close();
    cluster = null;
  }

  @Test
  void start_DisabledAfterEnabled_ShouldFailToStartWithDisablingNotSupportedError() {
    // Arrange: the Ledger runs with direct asset access enabled, and then stops.
    startCluster(true);
    cluster.getLedger().stop();

    // Act & Assert: a Ledger with it disabled refuses to start.
    ToStringConsumer logs = new ToStringConsumer();
    try (LedgerContainer ledger =
        cluster
            .createLedgerContainer()
            .withDirectAssetAccessEnabled(false)
            .withLogConsumer(logs)
            // The Ledger is expected to exit; a non-zero exit code makes start() fail.
            .withStartupCheckStrategy(
                new OneShotStartupCheckStrategy().withTimeout(Duration.ofMinutes(2)))) {
      assertThatThrownBy(ledger::start).isInstanceOf(ContainerLaunchException.class);

      // The error code distinguishes the refusal from other failures to start.
      assertThat(logs.toUtf8String())
          .contains(DISABLING_NOT_SUPPORTED_CODE)
          .contains("scalar.dl.ledger.direct_asset_access.enabled");
    }
  }

  @Test
  void start_EnabledAgainAfterEnabled_ShouldStart() {
    // Arrange
    startCluster(true);
    cluster.getLedger().stop();

    // Act & Assert
    try (LedgerContainer ledger = cluster.createLedgerContainer()) {
      ledger.start();
      assertThat(ledger.isRunning()).isTrue();
    }
  }

  @Test
  void start_UpgradedWithoutConfigTable_ShouldCreateTableOnlyWhenEnabled() throws Exception {
    // Arrange: an existing install upgraded without running Schema Loader does not have the config
    // table. Drop the one that the cluster created with Schema Loader.
    startCluster(false);
    cluster.getLedger().stop();
    StorageFactory factory =
        StorageFactory.create(cluster.getStorageConfig().getPropertiesForHost());
    DistributedStorageAdmin admin = factory.getStorageAdmin();
    DistributedStorage storage = factory.getStorage();
    try {
      admin.dropTable(NAMESPACE, CONFIG_TABLE);

      // Act & Assert: a Ledger with direct asset access disabled issues no DDL.
      try (LedgerContainer ledger = cluster.createLedgerContainer()) {
        ledger.start();
      }
      assertThat(admin.tableExists(NAMESPACE, CONFIG_TABLE)).isFalse();

      // Act & Assert: a Ledger with it enabled creates the table and records it.
      try (LedgerContainer ledger =
          cluster.createLedgerContainer().withDirectAssetAccessEnabled(true)) {
        ledger.start();
      }
      assertThat(admin.tableExists(NAMESPACE, CONFIG_TABLE)).isTrue();
      Optional<Result> record =
          storage.get(
              Get.newBuilder()
                  .namespace(NAMESPACE)
                  .table(CONFIG_TABLE)
                  .partitionKey(Key.ofText(NAME, DIRECT_ASSET_ACCESS_ENABLED))
                  .build());
      assertThat(record).isPresent();
      assertThat(record.get().getText(VALUE)).isEqualTo("true");
    } finally {
      storage.close();
      admin.close();
    }
  }

  private void startCluster(boolean directAssetAccessEnabled) {
    cluster =
        new LedgerTestCluster(
            AuthenticationMethod.HMAC, TransactionMode.CONSENSUS_COMMIT, getLedgerImage());
    if (directAssetAccessEnabled) {
      cluster.withDirectAssetAccessEnabled();
    }
    cluster.start();
  }
}
