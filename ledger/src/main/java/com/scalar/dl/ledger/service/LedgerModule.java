package com.scalar.dl.ledger.service;

import com.google.inject.AbstractModule;
import com.google.inject.Provides;
import com.google.inject.Singleton;
import com.google.inject.multibindings.Multibinder;
import com.google.inject.name.Named;
import com.scalar.db.api.DistributedStorage;
import com.scalar.db.api.DistributedStorageAdmin;
import com.scalar.db.api.DistributedTransactionAdmin;
import com.scalar.db.api.DistributedTransactionManager;
import com.scalar.db.config.DatabaseConfig;
import com.scalar.db.service.StorageFactory;
import com.scalar.db.service.TransactionFactory;
import com.scalar.dl.ledger.config.AuthenticationMethod;
import com.scalar.dl.ledger.config.LedgerConfig;
import com.scalar.dl.ledger.config.ServerConfig;
import com.scalar.dl.ledger.config.ServersHmacAuthenticatable;
import com.scalar.dl.ledger.contract.ContractLoader;
import com.scalar.dl.ledger.contract.ContractManager;
import com.scalar.dl.ledger.contract.ContractValidationFallbackPolicy;
import com.scalar.dl.ledger.contract.DisabledContractValidationFallbackPolicy;
import com.scalar.dl.ledger.crypto.AuditorKeyValidator;
import com.scalar.dl.ledger.crypto.CertificateManager;
import com.scalar.dl.ledger.crypto.Cipher;
import com.scalar.dl.ledger.crypto.CipherFactory;
import com.scalar.dl.ledger.crypto.ClientKeyValidator;
import com.scalar.dl.ledger.crypto.DigitalSignatureSigner;
import com.scalar.dl.ledger.crypto.HmacSigner;
import com.scalar.dl.ledger.crypto.SecretManager;
import com.scalar.dl.ledger.crypto.SignatureSigner;
import com.scalar.dl.ledger.database.CertificateRegistry;
import com.scalar.dl.ledger.database.ContractRegistry;
import com.scalar.dl.ledger.database.FunctionRegistry;
import com.scalar.dl.ledger.database.NamespaceRegistry;
import com.scalar.dl.ledger.database.SecretRegistry;
import com.scalar.dl.ledger.database.TransactionManager;
import com.scalar.dl.ledger.database.scalardb.DefaultTamperEvidentAssetComposer;
import com.scalar.dl.ledger.database.scalardb.LedgerConfigGuard;
import com.scalar.dl.ledger.database.scalardb.LedgerNamespaceRegistry;
import com.scalar.dl.ledger.database.scalardb.ScalarCertificateRegistry;
import com.scalar.dl.ledger.database.scalardb.ScalarContractRegistry;
import com.scalar.dl.ledger.database.scalardb.ScalarFunctionRegistry;
import com.scalar.dl.ledger.database.scalardb.ScalarNamespaceResolver;
import com.scalar.dl.ledger.database.scalardb.ScalarSecretRegistry;
import com.scalar.dl.ledger.database.scalardb.ScalarTransactionManager;
import com.scalar.dl.ledger.database.scalardb.TableMetadataProvider;
import com.scalar.dl.ledger.database.scalardb.TamperEvidentAssetComposer;
import com.scalar.dl.ledger.database.scalardb.TransactionStateManager;
import com.scalar.dl.ledger.function.FunctionLoader;
import com.scalar.dl.ledger.function.FunctionManager;
import com.scalar.dl.ledger.namespace.DefaultNamespaceContractExecutionChecker;
import com.scalar.dl.ledger.namespace.NamespaceManager;
import java.security.PermissionCollection;
import java.security.Permissions;
import java.security.ProtectionDomain;
import java.util.Base64;
import javax.annotation.Nullable;

public class LedgerModule extends AbstractModule {
  private static final String DUMMY_CIPHER_KEY = "dummy-cipher-key";
  private static final String SALT = "RnW+ANA7ucRdXmRI125kMimsSos=";
  private final LedgerConfig config;
  private final DatabaseConfig databaseConfig;

  public LedgerModule(LedgerConfig config) {
    this.config = config;
    this.databaseConfig = config.getDatabaseConfig();
  }

  @Override
  protected void configure() {
    bind(CertificateManager.class).in(Singleton.class);
    bind(CertificateRegistry.class).to(ScalarCertificateRegistry.class).in(Singleton.class);
    bind(SecretManager.class).in(Singleton.class);
    bind(SecretRegistry.class).to(ScalarSecretRegistry.class).in(Singleton.class);
    bind(ContractManager.class).in(Singleton.class);
    bind(ContractRegistry.class).to(ScalarContractRegistry.class).in(Singleton.class);
    bind(ContractLoader.class).in(Singleton.class);
    bind(FunctionManager.class).in(Singleton.class);
    bind(FunctionRegistry.class).to(ScalarFunctionRegistry.class).in(Singleton.class);
    bind(FunctionLoader.class).in(Singleton.class);
    bind(TransactionManager.class).to(ScalarTransactionManager.class).in(Singleton.class);
    bind(TamperEvidentAssetComposer.class).to(DefaultTamperEvidentAssetComposer.class);
    bind(TransactionStateManager.class).in(Singleton.class);
    bind(ClientKeyValidator.class).in(Singleton.class);
    bind(AuditorKeyValidator.class).in(Singleton.class);
    bind(NamespaceManager.class).in(Singleton.class);
    bind(NamespaceRegistry.class).to(LedgerNamespaceRegistry.class).in(Singleton.class);
    bind(ScalarNamespaceResolver.class).in(Singleton.class);
    bind(LedgerConfigGuard.class).in(Singleton.class);

    // to manage the list of transaction and storage tables for a namespace in Ledger
    Multibinder<TableMetadataProvider> binder =
        Multibinder.newSetBinder(binder(), TableMetadataProvider.class);
    binder.addBinding().to(ScalarTransactionManager.class);
    binder.addBinding().to(ScalarCertificateRegistry.class);
    binder.addBinding().to(ScalarSecretRegistry.class);
    binder.addBinding().to(ScalarContractRegistry.class);
    binder.addBinding().to(ScalarFunctionRegistry.class);
  }

  @Provides
  DatabaseConfig provideDatabaseConfig() {
    return databaseConfig;
  }

  @Provides
  ServerConfig provideServerConfig() {
    return config;
  }

  @Provides
  LedgerConfig provideLedgerConfig() {
    return config;
  }

  /**
   * The fallback validation of registered contracts is allowed only in the namespaces created for
   * import, and only when the Auditor is enabled so that a replaced contract is detected.
   */
  @Provides
  @Singleton
  ContractValidationFallbackPolicy provideContractValidationFallbackPolicy(
      NamespaceManager namespaceManager) {
    if (!config.isAuditorEnabled()) {
      return new DisabledContractValidationFallbackPolicy();
    }
    return namespaceManager::isImported;
  }

  @Provides
  @Singleton
  DefaultNamespaceContractExecutionChecker provideDefaultNamespaceContractExecutionChecker(
      NamespaceManager namespaceManager) {
    return new DefaultNamespaceContractExecutionChecker(
        config.isDefaultNamespaceContractExecutionEnabled(), namespaceManager);
  }

  @Provides
  AuthenticationMethod provideAuthenticationMethod() {
    return config.getAuthenticationMethod();
  }

  @Provides
  ServersHmacAuthenticatable getServersHmacAuthenticatable() {
    return config;
  }

  @Nullable
  @Singleton
  @Provides
  SignatureSigner provideSignatureSigner() {
    if (!config.isProofEnabled()) {
      return null;
    }
    if (config.getServersAuthenticationHmacSecretKey() == null) {
      return new DigitalSignatureSigner(config.getProofPrivateKey());
    } else {
      return new HmacSigner(config.getServersAuthenticationHmacSecretKey());
    }
  }

  @Provides
  @Singleton
  StorageFactory provideStorageFactory() {
    return StorageFactory.create(databaseConfig.getProperties());
  }

  @Provides
  @Singleton
  DistributedStorage provideDistributedStorage() {
    DistributedStorage storage = provideStorageFactory().getStorage();
    storage.withNamespace(config.getNamespace());
    return storage;
  }

  @Provides
  @Singleton
  DistributedStorageAdmin provideDistributedStorageAdmin() {
    return provideStorageFactory().getStorageAdmin();
  }

  @Provides
  @Singleton
  TransactionFactory provideTransactionFactory() {
    return TransactionFactory.create(databaseConfig.getProperties());
  }

  @Provides
  @Singleton
  DistributedTransactionManager provideDistributedTransactionManager() {
    DistributedTransactionManager manager = provideTransactionFactory().getTransactionManager();
    manager.withNamespace(config.getNamespace());
    return manager;
  }

  @Provides
  @Singleton
  DistributedTransactionAdmin provideDistributedTransactionAdmin() {
    return provideTransactionFactory().getTransactionAdmin();
  }

  @Provides
  @Singleton
  ProtectionDomain provideProtectionDomain() {
    return getProtectionDomain();
  }

  @Provides
  @Singleton
  @Named("SecretRegistry")
  @SuppressWarnings("unused")
  Cipher provideCipher() {
    if (config.getAuthenticationMethod() == AuthenticationMethod.HMAC) {
      return CipherFactory.create(config.getHmacCipherKey(), Base64.getDecoder().decode(SALT));
    } else {
      // this cipher key won't be used.
      return CipherFactory.create(DUMMY_CIPHER_KEY, Base64.getDecoder().decode(SALT));
    }
  }

  /**
   * Returns the {@code ProtectionDomain} that sandboxes contracts and functions. Their classes are
   * defined with this domain (see {@code ContractLoader} and {@code FunctionLoader}). Since the
   * domain is constructed directly with the permission collection below, the policy file is not
   * consulted for it.
   *
   * @return the {@code ProtectionDomain} for contracts and functions
   */
  public static ProtectionDomain getProtectionDomain() {
    // (null, null) means that it denies all if java.security.manager is enabled
    PermissionCollection permissionCollection = new Permissions();
    permissionCollection.add(new RuntimePermission("createClassLoader"));
    // Note that no storage-specific permission is granted here. Database accesses issued from
    // within contracts are executed in a privileged block on the framework side (see
    // com.scalar.dl.ledger.database.scalardb.Privileged), so the storage drivers' housekeeping
    // (property and environment variable reads, ServiceLoader, socket connections) does not
    // require permissions in this domain.
    return new ProtectionDomain(null, permissionCollection);
  }
}
