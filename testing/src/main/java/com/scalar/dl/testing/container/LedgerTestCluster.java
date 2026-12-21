package com.scalar.dl.testing.container;

import com.scalar.db.schemaloader.SchemaLoader;
import com.scalar.db.schemaloader.SchemaLoaderException;
import com.scalar.dl.ledger.config.AuthenticationMethod;
import com.scalar.dl.testing.config.TransactionMode;
import com.scalar.dl.testing.schema.TestSchemas;
import com.scalar.dl.testing.util.TestCertificates;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.output.Slf4jLogConsumer;

/**
 * Test cluster for Ledger integration tests using TestContainers.
 *
 * <p>This cluster starts a MySQL container for storage and a Ledger container.
 */
public class LedgerTestCluster extends AbstractTestCluster {
  private static final Logger logger = LoggerFactory.getLogger(LedgerTestCluster.class);

  private static final String LEDGER_NETWORK_ALIAS = "ledger";

  private final String ledgerImage;
  private LedgerContainer ledger;
  private boolean nonPrivilegedPortFunctionRegistrationEnabled = false;
  private boolean defaultNamespaceContractExecutionEnabled = true;
  private boolean directAssetAccessEnabled = false;

  /**
   * Creates a test cluster with default settings.
   *
   * @param authenticationMethod Authentication method
   */
  public LedgerTestCluster(AuthenticationMethod authenticationMethod) {
    this(authenticationMethod, TransactionMode.CONSENSUS_COMMIT);
  }

  /**
   * Creates a test cluster with specified transaction mode.
   *
   * @param authenticationMethod Authentication method
   * @param transactionMode Transaction mode
   */
  public LedgerTestCluster(
      AuthenticationMethod authenticationMethod, TransactionMode transactionMode) {
    this(authenticationMethod, transactionMode, LedgerContainer.DEFAULT_IMAGE);
  }

  /**
   * Creates a test cluster with specified Docker image.
   *
   * @param authenticationMethod Authentication method
   * @param transactionMode Transaction mode
   * @param ledgerImage Ledger Docker image
   */
  public LedgerTestCluster(
      AuthenticationMethod authenticationMethod,
      TransactionMode transactionMode,
      String ledgerImage) {
    super(authenticationMethod, transactionMode);
    this.ledgerImage = ledgerImage;
  }

  /**
   * Enables function registration via the non-privileged port using signed requests. This is
   * required for function registration when using a context namespace other than "default".
   *
   * @return This cluster instance
   */
  public LedgerTestCluster withNonPrivilegedPortFunctionRegistrationEnabled() {
    this.nonPrivilegedPortFunctionRegistrationEnabled = true;
    return this;
  }

  /**
   * Disables contract execution in the default namespace so that the Ledger rejects contract
   * execution requests whose context namespace is the default namespace.
   *
   * @return This cluster instance
   */
  public LedgerTestCluster withDefaultNamespaceContractExecutionDisabled() {
    this.defaultNamespaceContractExecutionEnabled = false;
    return this;
  }

  /**
   * Enables direct asset access on the Ledger.
   *
   * @return This cluster instance
   */
  public LedgerTestCluster withDirectAssetAccessEnabled() {
    this.directAssetAccessEnabled = true;
    return this;
  }

  @Override
  protected void startContainers() {
    // Create Ledger schema before starting the container (matches production deployment order)
    createLedgerSchema();

    ledger = createLedgerContainer();
    ledger.start();
    logger.info("Ledger container started on port {}", ledger.getPort());
  }

  /**
   * Creates a Ledger container configured in the same way as the one this cluster starts, and
   * connected to the same network and storage. It is not started. Use it to start another Ledger
   * node, for example, with a different configuration after stopping the one of this cluster.
   *
   * @return A new Ledger container that is not started
   */
  @SuppressWarnings("resource")
  public LedgerContainer createLedgerContainer() {
    LedgerContainer ledger = new LedgerContainer(ledgerImage);
    ledger.withNetwork(getNetwork()).withNetworkAliases(LEDGER_NETWORK_ALIAS);
    ledger.withStorageConfig(getStorageConfig());
    ledger.withAuthenticationMethod(authenticationMethod);
    ledger.withProofEnabled();
    ledger.withProofPrivateKey(TestCertificates.LEDGER_PRIVATE_KEY);
    ledger.withNamespaceCreationOptions(getSchemaCreationOptions());
    if (nonPrivilegedPortFunctionRegistrationEnabled) {
      ledger.withNonPrivilegedPortFunctionRegistrationEnabled();
    }
    if (!defaultNamespaceContractExecutionEnabled) {
      ledger.withDefaultNamespaceContractExecutionDisabled();
    }
    ledger.withDirectAssetAccessEnabled(directAssetAccessEnabled);
    ledger.withLogConsumer(new Slf4jLogConsumer(logger).withPrefix("ledger"));
    return ledger;
  }

  private void createLedgerSchema() {
    try {
      Properties props = getStorageConfig().getPropertiesForHost();
      SchemaLoader.load(props, TestSchemas.getLedgerSchema(), getSchemaCreationOptions(), true);
    } catch (SchemaLoaderException e) {
      throw new RuntimeException("Failed to create Ledger schema", e);
    }
  }

  @Override
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP",
      justification = "Exposing internal container is intentional for test access")
  public LedgerContainer getLedger() {
    return ledger;
  }

  @Override
  public void close() {
    logger.info("Stopping LedgerTestCluster");

    if (ledger != null) {
      try {
        ledger.stop();
      } catch (Exception e) {
        logger.warn("Error stopping Ledger container", e);
      }
    }

    super.close();
  }
}
