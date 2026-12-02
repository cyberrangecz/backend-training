package cz.cyberrange.platform.training.service.unit.services;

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
    backgroundSandboxCleanup.requestRemoval(3L, 7);

    then(sandboxApiService).should(timeout(2000)).requestCleanup(7);
  }

  @Test
  void requestsNothingForARunWithoutAllocation() {
    backgroundSandboxCleanup.requestRemoval(3L, null);

    then(sandboxApiService).should(never()).requestCleanup(any());
  }

  @Test
  void waitsForTheTransactionToCommit() throws InterruptedException {
    TransactionSynchronizationManager.initSynchronization();

    backgroundSandboxCleanup.requestRemoval(3L, 7);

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

    backgroundSandboxCleanup.requestRemoval(3L, 7);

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

    backgroundSandboxCleanup.requestRemoval(3L, 7);

    assertTrue(called.await(2, TimeUnit.SECONDS));
  }
}
