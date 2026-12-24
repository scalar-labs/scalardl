package com.scalar.dl.ledger.config;

import static com.google.common.base.Preconditions.checkArgument;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.MoreObjects;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.moandjiezana.toml.Toml;
import com.scalar.db.config.DatabaseConfig;
import com.scalar.db.storage.jdbc.JdbcConfig;
import com.scalar.db.transaction.consensuscommit.ConsensusCommitConfig;
import com.scalar.dl.ledger.error.LedgerError;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import javax.annotation.concurrent.Immutable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Immutable
@SuppressFBWarnings("JCIP_FIELD_ISNT_FINAL_IN_IMMUTABLE_CLASS")
public final class LedgerConfig implements ServerConfig, ServersHmacAuthenticatable {
  private static final Logger LOGGER = LoggerFactory.getLogger(LedgerConfig.class);
  @VisibleForTesting static final String PRODUCT_NAME = "scalardl";
  @VisibleForTesting static final String SERVICE_NAME = "ledger";
  @VisibleForTesting static final String DEFAULT_NAME = "Scalar Ledger";
  @VisibleForTesting static final String DEFAULT_NAMESPACE = "scalar";
  @VisibleForTesting static final int DEFAULT_PORT = 50051;
  @VisibleForTesting static final int DEFAULT_PRIVILEGED_PORT = 50052;
  @VisibleForTesting static final int DEFAULT_ADMIN_PORT = 50053;
  @VisibleForTesting static final int DEFAULT_PROMETHEUS_EXPORTER_PORT = 8080;
  @VisibleForTesting static final int DEFAULT_DECOMMISSIONING_DURATION_SECS = 30;
  @VisibleForTesting static final boolean DEFAULT_TLS_ENABLED = false;
  @VisibleForTesting static final boolean DEFAULT_PROOF_ENABLED = false;
  @VisibleForTesting static final boolean DEFAULT_FUNCTION_ENABLED = true;
  @VisibleForTesting static final boolean DEFAULT_AUDITOR_ENABLED = false;
  @VisibleForTesting static final String DEFAULT_AUDITOR_CERT_HOLDER_ID = "auditor";
  @VisibleForTesting static final int DEFAULT_AUDITOR_CERT_VERSION = 1;
  @VisibleForTesting static final boolean DEFAULT_DIRECT_ASSET_ACCESS_ENABLED = false;
  @VisibleForTesting static final boolean DEFAULT_TX_STATE_MANAGEMENT_ENABLED = false;
  @VisibleForTesting static final boolean DEFAULT_TRANSACTION_STATE_PURGE_ENABLED = false;

  @VisibleForTesting
  static final boolean DEFAULT_DEFAULT_NAMESPACE_CONTRACT_EXECUTION_ENABLED = true;

  @VisibleForTesting
  static final AuthenticationMethod DEFAULT_AUTHENTICATION_METHOD =
      AuthenticationMethod.DIGITAL_SIGNATURE;

  @VisibleForTesting
  static final boolean DEFAULT_NON_PRIVILEGED_PORT_FUNCTION_REGISTRATION_ENABLED = false;

  @VisibleForTesting
  static final boolean DEFAULT_NON_PRIVILEGED_PORT_FUNCTION_OVERWRITE_ENABLED = false;

  private static final String PREFIX = "scalar.dl.ledger.";
  private static final String SERVER_PREFIX = PREFIX + "server.";
  private static final String TRANSACTION_STATE_PURGE_PREFIX = PREFIX + "transaction_state_purge.";

  /**
   * <code>scalar.dl.ledger.name</code> (Optional)<br>
   * Name of ledger ("Scalar Ledger" by default). It is used to identify a ledger.
   */
  public static final String NAME = PREFIX + "name";

  /**
   * <code>scalar.dl.ledger.namespace</code> (Optional)<br>
   * Namespace of ledger tables ("scalar" by default)
   */
  public static final String NAMESPACE = PREFIX + "namespace";

  /**
   * <code>scalar.dl.ledger.namespace.creation_options.&lt;key&gt;</code> (Optional)<br>
   * Options passed to ScalarDB when creating a namespace and its tables, such as {@code
   * replication-factor} for Cassandra and {@code no-scaling} for DynamoDB. The keys are the same as
   * the option names of ScalarDB Schema Loader, and the keys and values are passed to ScalarDB as
   * they are. The options take effect only when a namespace is newly created. Note that the prefix
   * is not related to {@link #NAMESPACE} although it looks nested.
   */
  public static final String NAMESPACE_CREATION_OPTIONS_PREFIX =
      PREFIX + "namespace.creation_options.";

  /**
   * <code>scalar.dl.ledger.authentication.method</code> (Optional)<br>
   * The authentication method for clients and Ledger servers. {@code "digital-signature"} (default)
   * or {@code "hmac"} can be specified.
   */
  public static final String AUTHENTICATION_METHOD = PREFIX + "authentication.method";

  /**
   * <code>scalar.dl.ledger.authentication.hmac.cipher_key</code> (Optional)<br>
   * A cipher key used to encrypt and decrypt the HMAC secret keys of client entities. This variable
   * is used only when <code>scalar.dl.ledger.authentication.method</code> is "hmac". Please set an
   * unpredictable and long enough value.
   */
  public static final String AUTHENTICATION_HMAC_CIPHER_KEY =
      PREFIX + "authentication.hmac.cipher_key";

  /**
   * <code>scalar.dl.ledger.server.port</code><br>
   * Server port (50051 by default).
   */
  public static final String SERVER_PORT = SERVER_PREFIX + "port";

  /**
   * <code>scalar.dl.ledger.server.privileged_port</code><br>
   * Server privileged port (50052 by default).
   */
  public static final String SERVER_PRIVILEGED_PORT = SERVER_PREFIX + "privileged_port";

  /**
   * <code>scalar.dl.ledger.server.admin_port</code><br>
   * Server admin port (50053 by default).
   */
  public static final String SERVER_ADMIN_PORT = SERVER_PREFIX + "admin_port";

  /**
   * <code>scalar.dl.ledger.server.prometheus_exporter_port</code><br>
   * Prometheus exporter port (8080 by default). Prometheus exporter will not be started if a
   * negative number is given.
   */
  public static final String SERVER_PROMETHEUS_EXPORTER_PORT =
      SERVER_PREFIX + "prometheus_exporter_port";

  /**
   * <code>scalar.dl.ledger.server.decommissioning_duration_secs</code> (Optional)<br>
   * Decommissioning duration (30 seconds by default) where the servers are running but returning
   * NOT_SERVING to a gRPC health check request.
   */
  public static final String SERVER_DECOMMISSIONING_DURATION_SECS =
      SERVER_PREFIX + "decommissioning_duration_secs";

  /**
   * <code>scalar.dl.ledger.server.tls.enabled</code><br>
   * A flag to enable TLS between clients and servers (false by default).
   */
  public static final String SERVER_TLS_ENABLED = SERVER_PREFIX + "tls.enabled";

  /**
   * <code>scalar.dl.ledger.server.tls.cert_chain_path</code><br>
   * Certificate chain file used for TLS communication.
   */
  public static final String SERVER_TLS_CERT_CHAIN_PATH = SERVER_PREFIX + "tls.cert_chain_path";

  /**
   * <code>scalar.dl.ledger.server.tls.private_key_path</code><br>
   * Private key file used for TLS communication.
   */
  public static final String SERVER_TLS_PRIVATE_KEY_PATH = SERVER_PREFIX + "tls.private_key_path";

  /**
   * <code>scalar.dl.ledger.server.grpc.max_inbound_message_size</code> (Optional)<br>
   * The maximum message size allowed for a single gRPC frame. If an inbound message larger than
   * this limit is received, it will not be processed, and the RPC will fail with
   * RESOURCE_EXHAUSTED.
   */
  public static final String SERVER_GRPC_MAX_INBOUND_MESSAGE_SIZE =
      SERVER_PREFIX + "grpc.max_inbound_message_size";

  /**
   * <code>scalar.dl.ledger.server.grpc.max_inbound_metadata_size</code> (Optional)<br>
   * The maximum size of metadata allowed to be received. This is cumulative size of the entries
   * with some overhead, as defined for HTTP/2's SETTINGS_MAX_HEADER_LIST_SIZE. The default is 8
   * KiB.
   */
  public static final String SERVER_GRPC_MAX_INBOUND_METADATA_SIZE =
      SERVER_PREFIX + "grpc.max_inbound_metadata_size";

  /**
   * <code>scalar.dl.ledger.proof.enabled</code><br>
   * A flag to enable asset proof that is used to verify assets (false by default). This feature
   * must be enabled in both client and server.
   */
  public static final String PROOF_ENABLED = PREFIX + "proof.enabled";

  /**
   * <code>scalar.dl.ledger.proof.private_key_path</code><br>
   * The path of a private key file in PEM format. Either this or <code>
   * scalar.dl.ledger.proof.private_key_pem
   * </code> is used for signing proofs with digital signatures. The signatures are also used for
   * Auditor to authenticate the corresponding proofs from Ledger if <code>
   * scalar.dl.ledger.servers.authentication.hmac.secret_key</code> is empty.
   */
  public static final String PROOF_PRIVATE_KEY_PATH = PREFIX + "proof.private_key_path";

  /**
   * <code>scalar.dl.ledger.proof.private_key_pem</code><br>
   * PEM-encoded private key data. Either this or <code>scalar.dl.ledger.proof.private_key_path
   * </code> is used for signing proofs with digital signatures. The signatures are also used for
   * Auditor to authenticate the corresponding proofs from Ledger if <code>
   * scalar.dl.ledger.servers.authentication.hmac.secret_key</code> is empty.
   */
  public static final String PROOF_PRIVATE_KEY_PEM = PREFIX + "proof.private_key_pem";

  /**
   * <code>scalar.dl.ledger.function.enabled</code><br>
   * A flag to enable function for mutable database (true by default).
   */
  public static final String FUNCTION_ENABLED = PREFIX + "function.enabled";

  /**
   * <code>scalar.dl.ledger.function.non_privileged_port_registration.enabled</code><br>
   * A flag to enable function registration via non-privileged port with a signed request (false by
   * default).
   */
  public static final String NON_PRIVILEGED_PORT_FUNCTION_REGISTRATION_ENABLED =
      PREFIX + "function.non_privileged_port_registration.enabled";

  /**
   * <code>scalar.dl.ledger.function.non_privileged_port_registration.overwrite.enabled</code><br>
   * A flag to allow overwriting an existing function when registering via non-privileged port
   * (false by default).
   */
  public static final String NON_PRIVILEGED_PORT_FUNCTION_OVERWRITE_ENABLED =
      PREFIX + "function.non_privileged_port_registration.overwrite.enabled";

  /**
   * <code>scalar.dl.ledger.auditor.enabled</code><br>
   * A flag to enable Auditor (false by default).
   */
  public static final String AUDITOR_ENABLED = PREFIX + "auditor.enabled";

  /**
   * <code>scalar.dl.ledger.servers.authentication.hmac.secret_key</code><br>
   * A secret key of HMAC for the authentication of messages between (Ledger and Auditor) servers.
   * The same key has to be set in the corresponding Auditor as well. If this is not set, Ledger
   * uses digital signature authentication using scalar.dl.ledger.proof.private_key_pem/path for
   * signing and scalar.dl.ledger.auditor.cert_holder_id and its corresponding certificate (stored
   * in the database) for verification.
   */
  public static final String SERVERS_AUTHENTICATION_HMAC_SECRET_KEY =
      PREFIX + "servers.authentication.hmac.secret_key";

  /**
   * <code>scalar.dl.ledger.auditor.cert_holder_id</code><br>
   * Auditor certificate holder ID ("auditor" by default).
   *
   * @deprecated This will be deleted in release 5.0.0 since Ledger-Auditor authentication will use
   *     HMAC only.
   */
  @Deprecated public static final String AUDITOR_CERT_HOLDER_ID = PREFIX + "auditor.cert_holder_id";

  /**
   * <code>scalar.dl.ledger.auditor.cert_version</code><br>
   * Auditor certificate version (1 by default).
   *
   * @deprecated This will be deleted in release 5.0.0 since Ledger-Auditor authentication will use
   *     HMAC only.
   */
  @Deprecated public static final String AUDITOR_CERT_VERSION = PREFIX + "auditor.cert_version";

  /**
   * <code>scalar.dl.ledger.executable_contracts</code><br>
   * Binary names of contracts that can be executed. Please use the following format.
   *
   * <pre>{@code
   * [[contracts]]
   * contract-binary-name = "com.org1.contract.StateUpdater"
   *
   * [[contracts]]
   * contract-binary-name = "com.org1.contract.StateReader"
   * }</pre>
   */
  public static final String EXECUTABLE_CONTRACTS = PREFIX + "executable_contracts";

  /**
   * <code>scalar.dl.ledger.direct_asset_access.enabled</code><br>
   * A flag to access asset table directly without going through asset_metadata (false by default).
   * This should be set to false for some databases such as Cassandra that incur multiple database
   * lookups for scanning a clustering key with limit 1. Once this is set to true, it cannot be set
   * back to false because the asset_metadata table is not maintained while it is enabled. The
   * Ledger records that it has run with this enabled in the config table and refuses to start if
   * this is set back to false.
   */
  public static final String DIRECT_ASSET_ACCESS_ENABLED = PREFIX + "direct_asset_access.enabled";

  /**
   * <code>scalar.dl.ledger.tx_state_management.enabled</code><br>
   * A flag to manage transaction states by Ledger (false by default). This must be enabled when
   * using JdbcTransactionManager as the transaction manager of ScalarDB.
   */
  public static final String TX_STATE_MANAGEMENT_ENABLED = PREFIX + "tx_state_management.enabled";

  /**
   * <code>scalar.dl.ledger.transaction_state_purge.enabled</code> (Optional)<br>
   * The master switch for transaction state purge (false by default). While disabled, the Ledger
   * rejects transaction state purge (finish) requests so that transaction states are not deleted
   * unintentionally. This must be enabled together with the corresponding Auditor setting to allow
   * purge. Note that transaction state purge is currently supported only when Auditor is enabled
   * and the Consensus Commit transaction manager is used.
   *
   * <p>Enabling this forces ScalarDB's <code>
   * scalar.db.consensus_commit.coordinator.write_set_logging.enabled</code> on (overriding an
   * explicit false), because finishing a transaction needs the Coordinator state's write set to
   * delete it. This only takes effect for transactions committed after purge is enabled;
   * Coordinator states committed beforehand carry no write set and are not reclaimed by purge.
   */
  public static final String TRANSACTION_STATE_PURGE_ENABLED =
      TRANSACTION_STATE_PURGE_PREFIX + "enabled";

  /**
   * <code>scalar.dl.ledger.default_namespace_contract_execution.enabled</code> (Optional)<br>
   * A flag to allow contract execution in the default namespace (true by default). While disabled,
   * the Ledger rejects contract execution requests whose context namespace is the default
   * namespace. The other requests in the default namespace, such as registering certificates,
   * secrets, contracts, and functions, and validating assets without Auditor, are not affected.
   *
   * <p>Regardless of this setting, the Ledger rejects such requests while a namespace created for
   * import exists, which is reflected in about a minute after the namespace is created or dropped.
   */
  public static final String DEFAULT_NAMESPACE_CONTRACT_EXECUTION_ENABLED =
      PREFIX + "default_namespace_contract_execution.enabled";

  private final Properties props;
  private String name;
  private String namespace;
  private Map<String, String> namespaceCreationOptions;
  private AuthenticationMethod authenticationMethod;
  private String hmacCipherKey;
  private int port;
  private int privilegedPort;
  private int adminPort;
  private int prometheusExporterPort;
  private int decommissioningDurationSecs;
  private boolean isServerTlsEnabled;
  private String serverTlsCertChainPath;
  private String serverTlsPrivateKeyPath;
  private GrpcServerConfig grpcServerConfig;
  private boolean isProofEnabled;
  private String proofPrivateKey;
  private boolean isFunctionEnabled;
  private boolean isNonPrivilegedPortFunctionRegistrationEnabled;
  private boolean isNonPrivilegedPortFunctionOverwriteEnabled;
  private boolean isAuditorEnabled;
  private String serversAuthHmacSecretKey;
  private String auditorCertHolderId;
  private int auditorCertVersion;
  private Set<String> executableContractNames;
  private boolean isDirectAssetAccessEnabled;
  private boolean isTxStateManagementEnabled;
  private boolean isTransactionStatePurgeEnabled;
  private boolean isDefaultNamespaceContractExecutionEnabled;
  private boolean isConsensusCommitEnabled;

  public LedgerConfig(File propertiesFile) throws IOException {
    try (FileInputStream stream = new FileInputStream(propertiesFile)) {
      props = new Properties();
      props.load(stream);
    }
    load();
  }

  public LedgerConfig(InputStream stream) throws IOException {
    props = new Properties();
    props.load(stream);
    load();
  }

  public LedgerConfig(Properties properties) {
    props = new Properties();
    props.putAll(properties);
    load();
  }

  public DatabaseConfig getDatabaseConfig() {
    return new DatabaseConfig(props);
  }

  public String getProductName() {
    return PRODUCT_NAME;
  }

  @Override
  public String getServiceName() {
    return SERVICE_NAME;
  }

  @Override
  public String getName() {
    return name;
  }

  @Override
  public String getNamespace() {
    return namespace;
  }

  @Override
  public Map<String, String> getNamespaceCreationOptions() {
    return ImmutableMap.copyOf(namespaceCreationOptions);
  }

  public AuthenticationMethod getAuthenticationMethod() {
    return authenticationMethod;
  }

  @Nullable
  public String getHmacCipherKey() {
    return hmacCipherKey;
  }

  @Override
  public int getPort() {
    return port;
  }

  @Override
  public int getPrivilegedPort() {
    return privilegedPort;
  }

  @Override
  public int getAdminPort() {
    return adminPort;
  }

  @Override
  public int getPrometheusExporterPort() {
    return prometheusExporterPort;
  }

  @Override
  public int getDecommissioningDurationSecs() {
    return decommissioningDurationSecs;
  }

  @Override
  public boolean isServerTlsEnabled() {
    return isServerTlsEnabled;
  }

  @Override
  public String getServerTlsCertChainPath() {
    return serverTlsCertChainPath;
  }

  @Override
  public String getServerTlsPrivateKeyPath() {
    return serverTlsPrivateKeyPath;
  }

  @Override
  public GrpcServerConfig getGrpcServerConfig() {
    return grpcServerConfig;
  }

  public boolean isProofEnabled() {
    return isProofEnabled;
  }

  public String getProofPrivateKey() {
    return proofPrivateKey;
  }

  public boolean isFunctionEnabled() {
    return isFunctionEnabled;
  }

  public boolean isNonPrivilegedPortFunctionRegistrationEnabled() {
    return isNonPrivilegedPortFunctionRegistrationEnabled;
  }

  public boolean isNonPrivilegedPortFunctionOverwriteEnabled() {
    return isNonPrivilegedPortFunctionOverwriteEnabled;
  }

  public boolean isAuditorEnabled() {
    return isAuditorEnabled;
  }

  @Nullable
  @Override
  public String getServersAuthenticationHmacSecretKey() {
    return serversAuthHmacSecretKey;
  }

  @Deprecated
  @Nullable
  public String getAuditorCertHolderId() {
    return auditorCertHolderId;
  }

  @Deprecated
  public int getAuditorCertVersion() {
    return auditorCertVersion;
  }

  public Set<String> getExecutableContractNames() {
    return ImmutableSet.copyOf(executableContractNames);
  }

  public boolean isDirectAssetAccessEnabled() {
    return isDirectAssetAccessEnabled;
  }

  public boolean isTxStateManagementEnabled() {
    return isTxStateManagementEnabled;
  }

  public boolean isTransactionStatePurgeEnabled() {
    return isTransactionStatePurgeEnabled;
  }

  public boolean isDefaultNamespaceContractExecutionEnabled() {
    return isDefaultNamespaceContractExecutionEnabled;
  }

  /**
   * Returns whether the Consensus Commit transaction manager is used. Note that this must be used
   * instead of checking the runtime type of the {@code DistributedTransactionManager} that ScalarDB
   * creates since ScalarDB decorates it.
   *
   * @return whether the Consensus Commit transaction manager is used
   */
  public boolean isConsensusCommitEnabled() {
    return isConsensusCommitEnabled;
  }

  private void load() {
    name = ConfigUtils.getString(props, NAME, DEFAULT_NAME);
    namespace = ConfigUtils.getString(props, NAMESPACE, DEFAULT_NAMESPACE);
    namespaceCreationOptions =
        ConfigUtils.getStringMapByPrefix(props, NAMESPACE_CREATION_OPTIONS_PREFIX);
    authenticationMethod =
        AuthenticationMethod.get(
            Objects.requireNonNull(
                    ConfigUtils.getString(
                        props, AUTHENTICATION_METHOD, DEFAULT_AUTHENTICATION_METHOD.getMethod()))
                .toLowerCase(Locale.ROOT));
    if (authenticationMethod == AuthenticationMethod.HMAC) {
      hmacCipherKey = ConfigUtils.getString(props, AUTHENTICATION_HMAC_CIPHER_KEY, null);
      if (hmacCipherKey == null) {
        throw new IllegalArgumentException(
            LedgerError.CONFIG_CIPHER_KEY_REQUIRED_FOR_HMAC.buildMessage(
                AUTHENTICATION_HMAC_CIPHER_KEY));
      }
    }
    port = ConfigUtils.getInt(props, SERVER_PORT, DEFAULT_PORT);
    privilegedPort = ConfigUtils.getInt(props, SERVER_PRIVILEGED_PORT, DEFAULT_PRIVILEGED_PORT);
    adminPort = ConfigUtils.getInt(props, SERVER_ADMIN_PORT, DEFAULT_ADMIN_PORT);
    prometheusExporterPort =
        ConfigUtils.getInt(
            props, SERVER_PROMETHEUS_EXPORTER_PORT, DEFAULT_PROMETHEUS_EXPORTER_PORT);
    decommissioningDurationSecs =
        ConfigUtils.getInt(
            props, SERVER_DECOMMISSIONING_DURATION_SECS, DEFAULT_DECOMMISSIONING_DURATION_SECS);
    isServerTlsEnabled = ConfigUtils.getBoolean(props, SERVER_TLS_ENABLED, DEFAULT_TLS_ENABLED);
    serverTlsCertChainPath = ConfigUtils.getString(props, SERVER_TLS_CERT_CHAIN_PATH, null);
    serverTlsPrivateKeyPath = ConfigUtils.getString(props, SERVER_TLS_PRIVATE_KEY_PATH, null);
    grpcServerConfig =
        GrpcServerConfig.newBuilder()
            .maxInboundMessageSize(
                ConfigUtils.getInt(props, SERVER_GRPC_MAX_INBOUND_MESSAGE_SIZE, 0))
            .maxInboundMetadataSize(
                ConfigUtils.getInt(props, SERVER_GRPC_MAX_INBOUND_METADATA_SIZE, 0))
            .build();
    isProofEnabled = ConfigUtils.getBoolean(props, PROOF_ENABLED, DEFAULT_PROOF_ENABLED);
    if (isProofEnabled) {
      proofPrivateKey = ConfigUtils.getString(props, PROOF_PRIVATE_KEY_PEM, null);
      if (proofPrivateKey == null) {
        proofPrivateKey = ConfigUtils.getStringFromFilePath(props, PROOF_PRIVATE_KEY_PATH, null);
      }
    }
    isFunctionEnabled = ConfigUtils.getBoolean(props, FUNCTION_ENABLED, DEFAULT_FUNCTION_ENABLED);
    isNonPrivilegedPortFunctionRegistrationEnabled =
        ConfigUtils.getBoolean(
            props,
            NON_PRIVILEGED_PORT_FUNCTION_REGISTRATION_ENABLED,
            DEFAULT_NON_PRIVILEGED_PORT_FUNCTION_REGISTRATION_ENABLED);
    isNonPrivilegedPortFunctionOverwriteEnabled =
        ConfigUtils.getBoolean(
            props,
            NON_PRIVILEGED_PORT_FUNCTION_OVERWRITE_ENABLED,
            DEFAULT_NON_PRIVILEGED_PORT_FUNCTION_OVERWRITE_ENABLED);
    isAuditorEnabled = ConfigUtils.getBoolean(props, AUDITOR_ENABLED, DEFAULT_AUDITOR_ENABLED);
    if (isAuditorEnabled) {
      if (!isProofEnabled) {
        throw new IllegalArgumentException(
            LedgerError.CONFIG_PROOF_MUST_BE_ENABLED.buildMessage(PROOF_ENABLED));
      }
      serversAuthHmacSecretKey =
          ConfigUtils.getString(props, SERVERS_AUTHENTICATION_HMAC_SECRET_KEY, null);
      if (authenticationMethod == AuthenticationMethod.DIGITAL_SIGNATURE
          && proofPrivateKey == null) {
        throw new IllegalArgumentException(
            LedgerError.CONFIG_INVALID_AUTHENTICATION_SETTING_BETWEEN_LEDGER_AUDITOR.buildMessage(
                PROOF_PRIVATE_KEY_PATH, PROOF_PRIVATE_KEY_PEM));
      } else if (authenticationMethod == AuthenticationMethod.HMAC
          && serversAuthHmacSecretKey == null) {
        throw new IllegalArgumentException(
            LedgerError.CONFIG_INVALID_AUTHENTICATION_SETTING_BETWEEN_LEDGER_AUDITOR_HMAC
                .buildMessage(SERVERS_AUTHENTICATION_HMAC_SECRET_KEY));
      }
    } else { // Auditor disabled
      if (isProofEnabled) {
        checkArgument(
            proofPrivateKey != null,
            LedgerError.CONFIG_PRIVATE_KEY_PEM_OR_PATH_REQUIRED_FOR_PROOF_ENABLED.buildMessage(
                PROOF_PRIVATE_KEY_PEM, PROOF_PRIVATE_KEY_PATH));
      }
    }
    auditorCertHolderId =
        ConfigUtils.getString(props, AUDITOR_CERT_HOLDER_ID, DEFAULT_AUDITOR_CERT_HOLDER_ID);
    auditorCertVersion =
        ConfigUtils.getInt(props, AUDITOR_CERT_VERSION, DEFAULT_AUDITOR_CERT_VERSION);
    String executableContractsFile = ConfigUtils.getString(props, EXECUTABLE_CONTRACTS, null);
    executableContractNames =
        executableContractsFile == null
            ? Collections.emptySet()
            : loadContractNames(executableContractsFile);
    isDirectAssetAccessEnabled =
        ConfigUtils.getBoolean(
            props, DIRECT_ASSET_ACCESS_ENABLED, DEFAULT_DIRECT_ASSET_ACCESS_ENABLED);
    isTxStateManagementEnabled =
        ConfigUtils.getBoolean(
            props, TX_STATE_MANAGEMENT_ENABLED, DEFAULT_TX_STATE_MANAGEMENT_ENABLED);
    isTransactionStatePurgeEnabled =
        ConfigUtils.getBoolean(
            props, TRANSACTION_STATE_PURGE_ENABLED, DEFAULT_TRANSACTION_STATE_PURGE_ENABLED);
    isDefaultNamespaceContractExecutionEnabled =
        ConfigUtils.getBoolean(
            props,
            DEFAULT_NAMESPACE_CONTRACT_EXECUTION_ENABLED,
            DEFAULT_DEFAULT_NAMESPACE_CONTRACT_EXECUTION_ENABLED);
    validateTransactionManager();

    LOGGER.info(name + " is configured with " + this + " (credential information is omitted)");
  }

  private Set<String> loadContractNames(String file) {
    return new Toml()
        .read(new File(file)).getTables("contracts").stream()
            .map(c -> c.getString("contract-binary-name"))
            .collect(Collectors.toSet());
  }

  // The ScalarDB transaction managers that ScalarDL supports. Any other value (e.g.,
  // "single-crud-operation") is rejected because ScalarDL relies on multi-operation transactions.
  private static final ImmutableSet<String> SUPPORTED_TRANSACTION_MANAGERS =
      ImmutableSet.of(
          ConsensusCommitConfig.TRANSACTION_MANAGER_NAME, // "consensus-commit"
          JdbcConfig.TRANSACTION_MANAGER_NAME); // "jdbc"

  private void validateTransactionManager() {
    DatabaseConfig databaseConfig = new DatabaseConfig(props);
    String transactionManager = databaseConfig.getTransactionManager();

    validateTransactionStatePurge(transactionManager);

    if (JdbcConfig.TRANSACTION_MANAGER_NAME.equalsIgnoreCase(transactionManager)) {
      if (isAuditorEnabled && !isTxStateManagementEnabled) {
        throw new IllegalArgumentException(
            LedgerError.CONFIG_TX_STATE_MANAGEMENT_MUST_BE_ENABLED_FOR_JDBC_TRANSACTION
                .buildMessage(TX_STATE_MANAGEMENT_ENABLED));
      }
    } else if (ConsensusCommitConfig.TRANSACTION_MANAGER_NAME.equalsIgnoreCase(
        transactionManager)) {
      isConsensusCommitEnabled = true;

      if (isTxStateManagementEnabled) {
        throw new IllegalArgumentException(
            LedgerError.CONFIG_TX_STATE_MANAGEMENT_MUST_BE_DISABLED_FOR_CONSENSUS_COMMIT
                .buildMessage(TX_STATE_MANAGEMENT_ENABLED));
      }

      ConsensusCommitConfig consensusCommitConfig = new ConsensusCommitConfig(databaseConfig);
      if (consensusCommitConfig.isCoordinatorGroupCommitEnabled()) {
        throw new IllegalArgumentException(
            LedgerError.CONFIG_GROUP_COMMIT_MUST_BE_DISABLED.buildMessage(
                ConsensusCommitConfig.COORDINATOR_GROUP_COMMIT_ENABLED));
      }
      if (consensusCommitConfig.isCoordinatorWriteOmissionOnReadOnlyEnabled()) {
        LOGGER.warn(
            "Disabling the unsupported option '{}' because Coordinator writes are always necessary for ScalarDL",
            ConsensusCommitConfig.COORDINATOR_WRITE_OMISSION_ON_READ_ONLY_ENABLED);
        props.setProperty(
            ConsensusCommitConfig.COORDINATOR_WRITE_OMISSION_ON_READ_ONLY_ENABLED,
            Boolean.toString(false));
      }
      // finishTransaction needs the persisted Coordinator write set to delete Coordinator states
      // during transaction state purge. Force write-set logging on only when purge is enabled, so
      // purge-disabled deployments avoid the extra storage cost of the tx_write_set column.
      if (isTransactionStatePurgeEnabled
          && !consensusCommitConfig.isCoordinatorWriteSetLoggingEnabled()) {
        LOGGER.warn(
            "Enabling the option '{}' because it is required to delete Coordinator states during transaction state purge",
            ConsensusCommitConfig.COORDINATOR_WRITE_SET_LOGGING_ENABLED);
        props.setProperty(
            ConsensusCommitConfig.COORDINATOR_WRITE_SET_LOGGING_ENABLED, Boolean.toString(true));
      }
    } else {
      throw new IllegalArgumentException(
          LedgerError.CONFIG_TRANSACTION_MANAGER_NOT_SUPPORTED.buildMessage(
              transactionManager, String.join(", ", SUPPORTED_TRANSACTION_MANAGERS)));
    }
  }

  // Transaction state purge is currently supported only with Auditor enabled and the Consensus
  // Commit transaction manager (see ScalarTransactionManager#finish for why the ScalarDL-managed
  // tx_state needs separate handling). Require Consensus Commit explicitly (a whitelist) and reject
  // every other transaction manager at startup, because finish() assumes Consensus Commit semantics
  // (finishTransaction deleting the Coordinator state).
  private void validateTransactionStatePurge(String transactionManager) {
    if (!isTransactionStatePurgeEnabled) {
      return;
    }
    if (!isAuditorEnabled) {
      throw new IllegalArgumentException(
          LedgerError.CONFIG_TRANSACTION_STATE_PURGE_NOT_SUPPORTED_WITHOUT_AUDITOR.buildMessage(
              TRANSACTION_STATE_PURGE_ENABLED));
    }
    if (!ConsensusCommitConfig.TRANSACTION_MANAGER_NAME.equalsIgnoreCase(transactionManager)) {
      throw new IllegalArgumentException(
          LedgerError.CONFIG_TRANSACTION_STATE_PURGE_NOT_SUPPORTED_FOR_TRANSACTION_MANAGER
              .buildMessage(TRANSACTION_STATE_PURGE_ENABLED, transactionManager));
    }
  }

  @Override
  public String toString() {
    // Credential information (e.g., private keys) is omitted for security reasons.
    return MoreObjects.toStringHelper(this)
        .add(NAME, getName())
        .add(NAMESPACE_CREATION_OPTIONS_PREFIX, getNamespaceCreationOptions())
        .add(AUTHENTICATION_METHOD, getAuthenticationMethod())
        .add(SERVER_PORT, getPort())
        .add(SERVER_PRIVILEGED_PORT, getPrivilegedPort())
        .add(SERVER_ADMIN_PORT, getAdminPort())
        .add(SERVER_PROMETHEUS_EXPORTER_PORT, getPrometheusExporterPort())
        .add(SERVER_DECOMMISSIONING_DURATION_SECS, getDecommissioningDurationSecs())
        .add(SERVER_TLS_ENABLED, isServerTlsEnabled())
        .add(SERVER_TLS_CERT_CHAIN_PATH, getServerTlsCertChainPath())
        .add(SERVER_GRPC_MAX_INBOUND_MESSAGE_SIZE, grpcServerConfig.getMaxInboundMessageSize())
        .add(SERVER_GRPC_MAX_INBOUND_METADATA_SIZE, grpcServerConfig.getMaxInboundMetadataSize())
        .add(PROOF_ENABLED, isProofEnabled())
        .add(FUNCTION_ENABLED, isFunctionEnabled())
        .add(
            NON_PRIVILEGED_PORT_FUNCTION_REGISTRATION_ENABLED,
            isNonPrivilegedPortFunctionRegistrationEnabled())
        .add(
            NON_PRIVILEGED_PORT_FUNCTION_OVERWRITE_ENABLED,
            isNonPrivilegedPortFunctionOverwriteEnabled())
        .add(AUDITOR_ENABLED, isAuditorEnabled())
        .add(AUDITOR_CERT_HOLDER_ID, getAuditorCertHolderId())
        .add(AUDITOR_CERT_VERSION, getAuditorCertVersion())
        .add(EXECUTABLE_CONTRACTS, getExecutableContractNames())
        .add(DIRECT_ASSET_ACCESS_ENABLED, isDirectAssetAccessEnabled())
        .add(TX_STATE_MANAGEMENT_ENABLED, isTxStateManagementEnabled())
        .add(TRANSACTION_STATE_PURGE_ENABLED, isTransactionStatePurgeEnabled())
        .add(
            DEFAULT_NAMESPACE_CONTRACT_EXECUTION_ENABLED,
            isDefaultNamespaceContractExecutionEnabled())
        .toString();
  }
}
