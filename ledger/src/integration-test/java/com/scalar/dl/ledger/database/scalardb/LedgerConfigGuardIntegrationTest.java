package com.scalar.dl.ledger.database.scalardb;

import static org.assertj.core.api.Assertions.assertThat;

import com.scalar.db.api.DistributedStorage;
import com.scalar.db.api.DistributedStorageAdmin;
import com.scalar.db.api.Get;
import com.scalar.db.api.Result;
import com.scalar.db.config.DatabaseConfig;
import com.scalar.db.io.Key;
import com.scalar.db.service.StorageFactory;
import com.scalar.dl.ledger.config.LedgerConfig;
import com.scalar.dl.ledger.namespace.Namespaces;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * Integration test for {@link LedgerConfigGuard} against a real storage backend, for the concurrent
 * start of multiple nodes on an install without the config table. Creating the table and writing
 * the record then conflict between the nodes, and how the table creation conflicts depends on the
 * storage, so it is tested here against each storage rather than with mocks. The behavior of a
 * single Ledger at startup is tested with containers in {@code LedgerDirectAssetAccessGuardTest} of
 * the testing module.
 *
 * <p>Storage connection settings come from {@code scalardb.*} system properties (default: Cassandra
 * on localhost), matching the other ledger integration tests.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class LedgerConfigGuardIntegrationTest {
  private static final String PROP_STORAGE = "scalardb.storage";
  private static final String PROP_CONTACT_POINTS = "scalardb.contact_points";
  private static final String PROP_USERNAME = "scalardb.username";
  private static final String PROP_PASSWORD = "scalardb.password";
  private static final String DEFAULT_STORAGE = "cassandra";
  private static final String DEFAULT_CONTACT_POINTS = "localhost";
  private static final String DEFAULT_USERNAME = "cassandra";
  private static final String DEFAULT_PASSWORD = "cassandra";

  private static final String NAMESPACE = "config_guard_it";
  private static final int NUM_NODES = 4;

  private DistributedStorage storage;
  private DistributedStorageAdmin storageAdmin;
  private ScalarNamespaceResolver resolver;
  private String physicalNamespace;
  private final List<DistributedStorage> nodeStorages = new ArrayList<>();
  private final List<DistributedStorageAdmin> nodeStorageAdmins = new ArrayList<>();

  @BeforeAll
  public void setUpBeforeClass() throws Exception {
    StorageFactory factory = StorageFactory.create(createProperties(false));
    storage = factory.getStorage();
    storageAdmin = factory.getStorageAdmin();
    resolver = new ScalarNamespaceResolver(new LedgerConfig(createProperties(false)));
    physicalNamespace = resolver.resolve(Namespaces.DEFAULT);
    storageAdmin.createNamespace(physicalNamespace, true);
  }

  @AfterAll
  public void tearDownAfterClass() throws Exception {
    if (storageAdmin != null) {
      storageAdmin.dropTable(physicalNamespace, LedgerConfigGuard.TABLE, true);
      storageAdmin.dropNamespace(physicalNamespace, true);
      storageAdmin.close();
    }
    if (storage != null) {
      storage.close();
    }
  }

  @AfterEach
  public void tearDown() throws Exception {
    nodeStorages.forEach(DistributedStorage::close);
    nodeStorages.clear();
    nodeStorageAdmins.forEach(DistributedStorageAdmin::close);
    nodeStorageAdmins.clear();
    // Each test starts from an install that does not have the config table.
    storageAdmin.dropTable(physicalNamespace, LedgerConfigGuard.TABLE, true);
  }

  private Properties createProperties(boolean directAssetAccessEnabled) {
    Properties props = new Properties();
    props.put(LedgerConfig.NAMESPACE, NAMESPACE);
    props.put(LedgerConfig.DIRECT_ASSET_ACCESS_ENABLED, Boolean.toString(directAssetAccessEnabled));
    props.put(DatabaseConfig.STORAGE, System.getProperty(PROP_STORAGE, DEFAULT_STORAGE));
    props.put(
        DatabaseConfig.CONTACT_POINTS,
        System.getProperty(PROP_CONTACT_POINTS, DEFAULT_CONTACT_POINTS));
    props.put(DatabaseConfig.USERNAME, System.getProperty(PROP_USERNAME, DEFAULT_USERNAME));
    props.put(DatabaseConfig.PASSWORD, System.getProperty(PROP_PASSWORD, DEFAULT_PASSWORD));
    return props;
  }

  private LedgerConfigGuard createGuard(boolean directAssetAccessEnabled) {
    // Each guard gets its own storage, as a starting Ledger node does. Sharing one would also share
    // its table metadata cache, which keeps the metadata of a table dropped by another test.
    Properties props = createProperties(directAssetAccessEnabled);
    StorageFactory factory = StorageFactory.create(props);
    DistributedStorage nodeStorage = factory.getStorage();
    DistributedStorageAdmin nodeStorageAdmin = factory.getStorageAdmin();
    nodeStorages.add(nodeStorage);
    nodeStorageAdmins.add(nodeStorageAdmin);
    return new LedgerConfigGuard(new LedgerConfig(props), nodeStorage, nodeStorageAdmin, resolver);
  }

  private Optional<Result> readRecord() throws Exception {
    return storage.get(
        Get.newBuilder()
            .namespace(physicalNamespace)
            .table(LedgerConfigGuard.TABLE)
            .partitionKey(
                Key.ofText(LedgerConfigGuard.NAME, LedgerConfigGuard.DIRECT_ASSET_ACCESS_ENABLED))
            .build());
  }

  @Test
  public void check_EnabledOnMultipleNodesConcurrently_ShouldAllStart() throws Exception {
    ExecutorService executor = Executors.newFixedThreadPool(NUM_NODES);
    try {
      CountDownLatch start = new CountDownLatch(1);
      List<Future<?>> futures = new ArrayList<>();
      for (int i = 0; i < NUM_NODES; i++) {
        LedgerConfigGuard guard = createGuard(true);
        futures.add(
            executor.submit(
                () -> {
                  start.await();
                  guard.check();
                  return null;
                }));
      }
      start.countDown();
      for (Future<?> future : futures) {
        future.get();
      }
    } finally {
      executor.shutdownNow();
    }

    Optional<Result> record = readRecord();
    assertThat(record).isPresent();
    assertThat(record.get().getText(LedgerConfigGuard.VALUE)).isEqualTo("true");
  }
}
