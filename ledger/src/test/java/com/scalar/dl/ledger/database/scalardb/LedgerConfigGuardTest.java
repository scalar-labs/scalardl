package com.scalar.dl.ledger.database.scalardb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scalar.db.api.DistributedStorage;
import com.scalar.db.api.DistributedStorageAdmin;
import com.scalar.db.api.Get;
import com.scalar.db.api.Put;
import com.scalar.db.api.PutIfNotExists;
import com.scalar.db.api.Result;
import com.scalar.db.api.TableMetadata;
import com.scalar.db.common.CoreError;
import com.scalar.db.exception.storage.ExecutionException;
import com.scalar.db.exception.storage.NoMutationException;
import com.scalar.dl.ledger.config.LedgerConfig;
import com.scalar.dl.ledger.error.LedgerError;
import com.scalar.dl.ledger.exception.DatabaseException;
import com.scalar.dl.ledger.exception.LedgerException;
import com.scalar.dl.ledger.namespace.Namespaces;
import java.util.Collections;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

public class LedgerConfigGuardTest {
  private static final String NAMESPACE = "scalar";
  private static final long ANY_UPDATED_AT = 1_700_000_000_000L;

  @Mock private LedgerConfig config;
  @Mock private DistributedStorage storage;
  @Mock private DistributedStorageAdmin storageAdmin;
  @Mock private ScalarNamespaceResolver namespaceResolver;
  private LedgerConfigGuard guard;

  @BeforeEach
  public void setUp() {
    MockitoAnnotations.openMocks(this);
    when(namespaceResolver.resolve(Namespaces.DEFAULT)).thenReturn(NAMESPACE);
    // No wait between the retries in the unit tests.
    guard = new LedgerConfigGuard(config, storage, storageAdmin, namespaceResolver, 0L);
  }

  private Result recordedTrue() {
    Result result = mock(Result.class);
    when(result.getText(LedgerConfigGuard.VALUE)).thenReturn("true");
    when(result.getBigInt(LedgerConfigGuard.UPDATED_AT)).thenReturn(ANY_UPDATED_AT);
    return result;
  }

  private IllegalArgumentException tableNotFound() {
    return new IllegalArgumentException(
        CoreError.TABLE_NOT_FOUND.buildCode() + " the table is missing");
  }

  @Test
  public void check_DisabledAndNoRecord_ShouldDoNothing() throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(false);
    when(storage.get(any())).thenReturn(Optional.empty());

    assertThatCode(() -> guard.check()).doesNotThrowAnyException();

    verify(storageAdmin, never())
        .createTable(anyString(), anyString(), any(TableMetadata.class), anyBoolean());
    verify(storage, never()).put(any(Put.class));
  }

  @Test
  public void check_DisabledAndTableNotFound_ShouldDoNothingWithoutCreatingTable()
      throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(false);
    when(storage.get(any())).thenThrow(tableNotFound());

    assertThatCode(() -> guard.check()).doesNotThrowAnyException();

    verify(storageAdmin, never())
        .createTable(anyString(), anyString(), any(TableMetadata.class), anyBoolean());
    verify(storage, never()).put(any(Put.class));
  }

  @Test
  public void check_DisabledAndReadingFails_ShouldThrowDatabaseException() throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(false);
    when(storage.get(any())).thenThrow(new ExecutionException("details"));

    assertThatThrownBy(() -> guard.check())
        .isInstanceOf(DatabaseException.class)
        .hasMessageContaining(LedgerError.READING_CONFIG_FAILED.buildCode());
  }

  @Test
  public void check_DisabledAndRecordedTrue_ShouldThrowLedgerException() throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(false);
    Result result = recordedTrue();
    when(storage.get(any())).thenReturn(Optional.of(result));

    assertThatThrownBy(() -> guard.check())
        .isInstanceOf(LedgerException.class)
        .hasMessageContaining(
            LedgerError.CONFIG_DISABLING_DIRECT_ASSET_ACCESS_NOT_SUPPORTED.buildCode())
        .hasMessageContaining(LedgerConfig.DIRECT_ASSET_ACCESS_ENABLED)
        .hasMessageContaining(NAMESPACE + "." + LedgerConfigGuard.TABLE);
    verify(storage, never()).put(any(Put.class));
  }

  @Test
  public void check_EnabledAndRecordedTrue_ShouldDoNothing() throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(true);
    Result result = recordedTrue();
    when(storage.get(any())).thenReturn(Optional.of(result));

    assertThatCode(() -> guard.check()).doesNotThrowAnyException();

    verify(storageAdmin, never())
        .createTable(anyString(), anyString(), any(TableMetadata.class), anyBoolean());
    verify(storage, never()).put(any(Put.class));
  }

  @Test
  public void check_EnabledAndNoRecord_ShouldCreateTableAndRecord() throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(true);
    when(storage.get(any())).thenReturn(Optional.empty());

    guard.check();

    verify(storageAdmin)
        .createTable(NAMESPACE, LedgerConfigGuard.TABLE, LedgerConfigGuard.TABLE_METADATA, true);
    ArgumentCaptor<Put> captor = ArgumentCaptor.forClass(Put.class);
    verify(storage).put(captor.capture());
    Put put = captor.getValue();
    assertThat(put.forNamespace()).hasValue(NAMESPACE);
    assertThat(put.forTable()).hasValue(LedgerConfigGuard.TABLE);
    assertThat(put.getPartitionKey().getColumns().get(0).getTextValue())
        .isEqualTo(LedgerConfigGuard.DIRECT_ASSET_ACCESS_ENABLED);
    assertThat(put.getColumns().get(LedgerConfigGuard.VALUE).getTextValue()).isEqualTo("true");
    assertThat(put.getCondition()).containsInstanceOf(PutIfNotExists.class);
  }

  @Test
  public void check_EnabledAndTableNotFound_ShouldCreateTableAndRecord() throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(true);
    when(storage.get(any())).thenThrow(tableNotFound());

    guard.check();

    verify(storageAdmin)
        .createTable(NAMESPACE, LedgerConfigGuard.TABLE, LedgerConfigGuard.TABLE_METADATA, true);
    verify(storage).put(any(Put.class));
  }

  @Test
  public void check_EnabledAndCreatingTableFailsButTableExists_ShouldRecord() throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(true);
    when(storage.get(any())).thenThrow(tableNotFound());
    doThrow(new ExecutionException("already exists"))
        .when(storageAdmin)
        .createTable(anyString(), anyString(), any(TableMetadata.class), anyBoolean());
    when(storageAdmin.tableExists(NAMESPACE, LedgerConfigGuard.TABLE)).thenReturn(true);

    guard.check();

    verify(storage).put(any(Put.class));
  }

  @Test
  public void check_EnabledAndAnotherNodeCreatedTableBetweenExistenceChecks_ShouldRecord()
      throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(true);
    when(storage.get(any())).thenThrow(tableNotFound());
    // createTable() with ifNotExists checks the existence twice, and throws this exception when
    // another node creates the table between the checks.
    doThrow(
            new IllegalArgumentException(
                CoreError.TABLE_ALREADY_EXISTS.buildCode() + " the table already exists"))
        .when(storageAdmin)
        .createTable(anyString(), anyString(), any(TableMetadata.class), anyBoolean());
    when(storageAdmin.tableExists(NAMESPACE, LedgerConfigGuard.TABLE)).thenReturn(true);

    guard.check();

    verify(storage).put(any(Put.class));
  }

  @Test
  public void check_EnabledAndCreatingTableFailsWithOtherIllegalArgument_ShouldThrowIt()
      throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(true);
    when(storage.get(any())).thenThrow(tableNotFound());
    IllegalArgumentException toThrow = new IllegalArgumentException("the namespace is missing");
    doThrow(toThrow)
        .when(storageAdmin)
        .createTable(anyString(), anyString(), any(TableMetadata.class), anyBoolean());

    assertThatThrownBy(() -> guard.check()).isSameAs(toThrow);
    verify(storageAdmin, times(1))
        .createTable(anyString(), anyString(), any(TableMetadata.class), anyBoolean());
    verify(storageAdmin, never()).tableExists(anyString(), anyString());
    verify(storage, never()).put(any(Put.class));
  }

  @Test
  public void check_EnabledAndCreatingTableFailsAndTableDoesNotExist_ShouldThrowDatabaseException()
      throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(true);
    when(storage.get(any())).thenThrow(tableNotFound());
    doThrow(new ExecutionException("permission denied"))
        .when(storageAdmin)
        .createTable(anyString(), anyString(), any(TableMetadata.class), anyBoolean());
    when(storageAdmin.tableExists(NAMESPACE, LedgerConfigGuard.TABLE)).thenReturn(false);

    assertThatThrownBy(() -> guard.check())
        .isInstanceOf(DatabaseException.class)
        .hasMessageContaining(LedgerError.CREATING_CONFIG_TABLE_FAILED.buildCode())
        .hasMessageContaining("permission denied");
    verify(storageAdmin, times(LedgerConfigGuard.MAX_ATTEMPTS))
        .createTable(anyString(), anyString(), any(TableMetadata.class), anyBoolean());
    verify(storage, never()).put(any(Put.class));
  }

  @Test
  public void
      check_EnabledAndCreatingTableConflictsWhileAnotherNodeIsCreating_ShouldRetryAndRecord()
          throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(true);
    when(storage.get(any())).thenThrow(tableNotFound());
    // The first attempt conflicts with another node that has not finished creating the table yet,
    // and the second attempt finds that the table exists.
    doThrow(new ExecutionException("conflict"))
        .doNothing()
        .when(storageAdmin)
        .createTable(anyString(), anyString(), any(TableMetadata.class), anyBoolean());
    when(storageAdmin.tableExists(NAMESPACE, LedgerConfigGuard.TABLE)).thenReturn(false);

    guard.check();

    verify(storageAdmin, times(2))
        .createTable(anyString(), anyString(), any(TableMetadata.class), anyBoolean());
    verify(storage).put(any(Put.class));
  }

  @Test
  public void check_EnabledAndAnotherNodeRecordedConcurrently_ShouldNotThrow() throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(true);
    Result result = recordedTrue();
    when(storage.get(any(Get.class))).thenReturn(Optional.empty()).thenReturn(Optional.of(result));
    doThrow(new NoMutationException("exists", Collections.emptyList()))
        .when(storage)
        .put(any(Put.class));

    assertThatCode(() -> guard.check()).doesNotThrowAnyException();

    verify(storage, times(2)).get(any(Get.class));
  }

  @Test
  public void check_EnabledAndTableNotVisibleRightAfterCreation_ShouldRetryWriting()
      throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(true);
    when(storage.get(any())).thenThrow(tableNotFound());
    doThrow(tableNotFound()).doNothing().when(storage).put(any(Put.class));

    guard.check();

    verify(storage, times(2)).put(any(Put.class));
  }

  @Test
  public void check_EnabledAndTableNeverVisible_ShouldThrowDatabaseExceptionAfterRetries()
      throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(true);
    when(storage.get(any())).thenThrow(tableNotFound());
    doThrow(tableNotFound()).when(storage).put(any(Put.class));

    assertThatThrownBy(() -> guard.check())
        .isInstanceOf(DatabaseException.class)
        .hasMessageContaining(LedgerError.WRITING_CONFIG_FAILED.buildCode());
    verify(storage, times(LedgerConfigGuard.MAX_ATTEMPTS)).put(any(Put.class));
  }

  @Test
  public void check_EnabledAndWritingFails_ShouldThrowDatabaseException() throws Exception {
    when(config.isDirectAssetAccessEnabled()).thenReturn(true);
    when(storage.get(any())).thenReturn(Optional.empty());
    doThrow(new ExecutionException("details")).when(storage).put(any(Put.class));

    assertThatThrownBy(() -> guard.check())
        .isInstanceOf(DatabaseException.class)
        .hasMessageContaining(LedgerError.WRITING_CONFIG_FAILED.buildCode());
  }
}
