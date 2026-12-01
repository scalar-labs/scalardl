package com.scalar.dl.ledger.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scalar.db.config.DatabaseConfig;
import com.scalar.dl.ledger.config.LedgerConfig;
import com.scalar.dl.ledger.contract.ContractValidationFallbackPolicy;
import com.scalar.dl.ledger.contract.DisabledContractValidationFallbackPolicy;
import com.scalar.dl.ledger.namespace.NamespaceManager;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

public class LedgerModuleTest {
  private static final String SOME_NAMESPACE = "some_namespace";
  private static final String SOME_PEM = "some_pem";
  @Mock private NamespaceManager namespaceManager;
  private Properties props;

  @BeforeEach
  public void setUp() {
    MockitoAnnotations.openMocks(this);
    props = new Properties();
    props.setProperty(DatabaseConfig.CONTACT_POINTS, "localhost");
  }

  @Test
  public void
      provideContractValidationFallbackPolicy_AuditorDisabled_ShouldReturnPolicyThatNeverAllowsFallback() {
    // Arrange
    props.setProperty(LedgerConfig.AUDITOR_ENABLED, "false");
    when(namespaceManager.isImported(SOME_NAMESPACE)).thenReturn(true);
    LedgerModule module = new LedgerModule(new LedgerConfig(props));

    // Act
    ContractValidationFallbackPolicy policy =
        module.provideContractValidationFallbackPolicy(namespaceManager);

    // Assert
    assertThat(policy).isInstanceOf(DisabledContractValidationFallbackPolicy.class);
    assertThat(policy.isFallbackAllowed(SOME_NAMESPACE)).isFalse();
    verify(namespaceManager, never()).isImported(anyString());
  }

  @Test
  public void
      provideContractValidationFallbackPolicy_AuditorEnabled_ShouldReturnPolicyThatAllowsFallbackOnlyInImportedNamespaces() {
    // Arrange
    props.setProperty(LedgerConfig.AUDITOR_ENABLED, "true");
    props.setProperty(LedgerConfig.PROOF_ENABLED, "true");
    props.setProperty(LedgerConfig.PROOF_PRIVATE_KEY_PEM, SOME_PEM);
    when(namespaceManager.isImported(SOME_NAMESPACE)).thenReturn(true);
    when(namespaceManager.isImported("another_namespace")).thenReturn(false);
    LedgerModule module = new LedgerModule(new LedgerConfig(props));

    // Act
    ContractValidationFallbackPolicy policy =
        module.provideContractValidationFallbackPolicy(namespaceManager);

    // Assert
    assertThat(policy.isFallbackAllowed(SOME_NAMESPACE)).isTrue();
    assertThat(policy.isFallbackAllowed("another_namespace")).isFalse();
    verify(namespaceManager).isImported(SOME_NAMESPACE);
    verify(namespaceManager).isImported("another_namespace");
  }
}
