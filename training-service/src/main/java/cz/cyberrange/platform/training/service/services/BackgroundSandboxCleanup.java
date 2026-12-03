package cz.cyberrange.platform.training.service.services;

import cz.cyberrange.platform.training.service.services.api.SandboxApiService;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Asks the sandbox service to remove sandboxes without making the caller wait for it or fail with
 * it. The request runs on its own thread under the authentication of the caller, and, when the
 * caller is inside a transaction, only once that transaction has committed.
 */
@Component
public class BackgroundSandboxCleanup {

  private static final Logger LOG = LoggerFactory.getLogger(BackgroundSandboxCleanup.class);

  private final SandboxApiService sandboxApiService;
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

  public BackgroundSandboxCleanup(SandboxApiService sandboxApiService) {
    this.sandboxApiService = sandboxApiService;
  }

  /**
   * Requests the forced removal of the sandbox of an allocation unit. A removal the sandbox service
   * refuses, such as while the first stage of the allocation runs, and any other failure of the
   * request is logged with the run and the unit, then dropped. Right before the request, the unit
   * is checked again and the removal is skipped, with a log entry, when it is held by another run.
   *
   * @param trainingRunId the id of the run the sandbox belonged to, named in the log
   * @param unitId the allocation unit id; nothing happens when it is null
   * @param heldByAnotherRun tells whether another run holds the unit; called on the removal thread
   */
  public void requestRemoval(Long trainingRunId, Integer unitId, BooleanSupplier heldByAnotherRun) {
    if (unitId == null) {
      return;
    }
    Runnable removal =
        new DelegatingSecurityContextRunnable(
            () -> {
              try {
                if (heldByAnotherRun.getAsBoolean()) {
                  LOG.info(
                      "Kept the sandbox of allocation unit {}, another run holds it after training run {} was deleted",
                      unitId,
                      trainingRunId);
                  return;
                }
                sandboxApiService.requestCleanup(unitId);
              } catch (RuntimeException ex) {
                LOG.error(
                    "Could not remove the sandbox of allocation unit {} of training run {}",
                    unitId,
                    trainingRunId,
                    ex);
              }
            });
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              executor.execute(removal);
            }
          });
    } else {
      executor.execute(removal);
    }
  }

  @PreDestroy
  void shutdown() {
    executor.shutdown();
  }
}
