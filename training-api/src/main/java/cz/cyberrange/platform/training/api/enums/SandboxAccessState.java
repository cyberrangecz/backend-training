package cz.cyberrange.platform.training.api.enums;

/** What a trainee's access to a training run finds in the sandbox the run works in */
public enum SandboxAccessState {

  /** The sandbox is built and usable */
  READY,
  /** The sandbox is being built, or waits to be built */
  PREPARING,
  /** Building or removing the sandbox failed; it must be removed before another one is built */
  FAILED,
  /** The sandbox is being removed */
  REMOVING,
  /** The run has no sandbox any more and none was built for it during this call */
  MISSING,
  /** The run's earlier sandbox is gone and a replacement was allocated during this call */
  REPLACED,
  /** Another sandbox of the trainee keeps one from being allocated for the run */
  BLOCKED
}
