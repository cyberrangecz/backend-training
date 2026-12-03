package cz.cyberrange.platform.training.service.unit.services;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;

import cz.cyberrange.platform.training.api.exceptions.MicroserviceApiException;
import cz.cyberrange.platform.training.api.exceptions.errors.PythonApiError;
import cz.cyberrange.platform.training.service.services.BackgroundSandboxCleanup;
import cz.cyberrange.platform.training.service.services.api.SandboxApiService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(MockitoExtension.class)
class BackgroundSandboxCleanupTest {

  private static final BooleanSupplier NOT_HELD = () -> false;

  @Mock private SandboxApiService sandboxApiService;

  private BackgroundSandboxCleanup backgroundSandboxCleanup;

  @BeforeEach
  void init() {
    backgroundSandboxCleanup = new BackgroundSandboxCleanup(sandboxApiService);
  }

  @AfterEach
  void shutDown() {
    TransactionSynchronizationManager.clear();
  }

  @Test
  void requestsRemovalOutsideATransactionAtOnce() {
    backgroundSandboxCleanup.requestRemoval(3L, 7, NOT_HELD);

    then(sandboxApiService).should(timeout(2000)).requestCleanup(7);
  }

  @Test
  void skipsTheRemovalWhenAnotherRunHoldsTheUnit() throws InterruptedException {
    CountDownLatch checked = new CountDownLatch(1);

    backgroundSandboxCleanup.requestRemoval(
        3L,
        7,
        () -> {
          checked.countDown();
          return true;
        });

    assertTrue(checked.await(2, TimeUnit.SECONDS));
    Thread.sleep(100);
    then(sandboxApiService).should(never()).requestCleanup(any());
  }

  @Test
  void checksTheUnitOnlyAfterTheTransactionCommitted() throws InterruptedException {
    AtomicBoolean checked = new AtomicBoolean();
    TransactionSynchronizationManager.initSynchronization();

    backgroundSandboxCleanup.requestRemoval(
        3L,
        7,
        () -> {
          checked.set(true);
          return false;
        });

    Thread.sleep(100);
    assertFalse(checked.get());
    TransactionSynchronizationManager.getSynchronizations()
        .forEach(TransactionSynchronization::afterCommit);
    then(sandboxApiService).should(timeout(2000)).requestCleanup(7);
  }

  @Test
  void requestsNothingForARunWithoutAllocation() {
    backgroundSandboxCleanup.requestRemoval(3L, null, NOT_HELD);

    then(sandboxApiService).should(never()).requestCleanup(any());
  }

  @Test
  void waitsForTheTransactionToCommit() throws InterruptedException {
    TransactionSynchronizationManager.initSynchronization();

    backgroundSandboxCleanup.requestRemoval(3L, 7, NOT_HELD);

    Thread.sleep(100);
    then(sandboxApiService).should(never()).requestCleanup(any());
    TransactionSynchronizationManager.getSynchronizations()
        .forEach(TransactionSynchronization::afterCommit);
    then(sandboxApiService).should(timeout(2000)).requestCleanup(7);
  }

  @Test
  void survivesARefusedRemoval() throws InterruptedException {
    CountDownLatch called = new CountDownLatch(1);
    given(sandboxApiService.requestCleanup(7))
        .willAnswer(
            invocation -> {
              called.countDown();
              throw new MicroserviceApiException(
                  HttpStatus.BAD_REQUEST, PythonApiError.of("First stage is running."));
            });

    backgroundSandboxCleanup.requestRemoval(3L, 7, NOT_HELD);

    assertTrue(called.await(2, TimeUnit.SECONDS));
  }

  @Test
  void survivesAnUnexpectedFailureOfARemoval() throws InterruptedException {
    CountDownLatch called = new CountDownLatch(1);
    given(sandboxApiService.requestCleanup(7))
        .willAnswer(
            invocation -> {
              called.countDown();
              throw new ClassCastException("No JWT authentication");
            });

    backgroundSandboxCleanup.requestRemoval(3L, 7, NOT_HELD);

    assertTrue(called.await(2, TimeUnit.SECONDS));
  }
}
