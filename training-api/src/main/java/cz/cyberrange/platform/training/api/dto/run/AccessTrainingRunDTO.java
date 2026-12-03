package cz.cyberrange.platform.training.api.dto.run;

import cz.cyberrange.platform.training.api.dto.AbstractLevelDTO;
import cz.cyberrange.platform.training.api.dto.BasicLevelInfoDTO;
import cz.cyberrange.platform.training.api.dto.hint.TakenHintDTO;
import cz.cyberrange.platform.training.api.enums.SandboxAccessState;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** Encapsulates information about Training Run, intended as a response to run accessing */
@Data
@Schema(description = "The run's current level and the context a trainee needs to work through it")
public class AccessTrainingRunDTO {

  @Schema(example = "1")
  private Long trainingRunID;

  @Schema(example = "false")
  private boolean showStepperBar;

  /** Plain sandbox UUID, never hashed; the caller is always this run's owner or an admin */
  @Schema(
      description = "UUID of the sandbox assigned to this run.",
      example = "d2f6b1c4-9a3e-4c07-8b52-1e7a5c9d3f80")
  private String sandboxInstanceRefId;

  /** The training run's current level, not necessarily the first level of the definition */
  @Schema(
      description =
          "The run's current level. Absent when the trainee stays on the run overview because the"
              + " run's sandbox is not ready.")
  private AbstractLevelDTO abstractLevelDTO;

  private List<BasicLevelInfoDTO> infoAboutLevels;

  @Schema(example = "1")
  private Long instanceId;

  @Schema(
      description = "Id of the training definition the run's instance was created from.",
      example = "1")
  private Long definitionId;

  @Schema(example = "Linux basics")
  private String trainingInstanceTitle;

  @Schema(
      description =
          "True when the instance is managed: trainees work only in sandboxes its organizer"
              + " allocated.",
      example = "false")
  private boolean managed;

  /**
   * False when the trainee stays on the run overview because a sandbox they allocated is not ready
   * yet, or blocks allocating another one. True also on a response without a level, meaning the run
   * has no sandbox yet and entering the instance's access token allocates one.
   */
  @Schema(
      description =
          "False when the trainee stays on the run overview: a sandbox they allocated is still"
              + " being built or removed, or blocks allocating another one. A response without a"
              + " level where this is true means the run has no sandbox yet, and entering the"
              + " access token allocates one.",
      example = "true")
  private boolean allowAllocate = true;

  /** The sandboxes the trainee allocated, set only when the trainee stays on the run overview */
  @Schema(
      description =
          "The sandboxes the caller allocated for themselves, set only when they stay on the run"
              + " overview.")
  private List<TraineeSandboxDTO> activeSandboxes;

  @Schema(
      description =
          "True when the caller already completed a run of this instance and has no running one."
              + " The completed run's id is in training_run_id, no level is set and no run or"
              + " sandbox was created, so the caller belongs on that run's results page.",
      example = "false")
  private boolean runCompleted;

  @Schema(
      description =
          "State of the sandbox the run works in, as found by this call. Absent when the instance"
              + " runs in a local environment, and on a response that only points to a completed"
              + " run. REPLACED means the run's earlier sandbox is gone and a replacement was"
              + " allocated; the response then carries a level only once the replacement is ready.",
      example = "READY")
  private SandboxAccessState sandboxState;

  @Schema(
      description =
          "The sandbox of the caller that keeps another one from being allocated for the run,"
              + " with the training instance and run it belongs to and whether it is still being"
              + " built. Set only when sandbox_state is BLOCKED.")
  private TraineeSandboxDTO blockingSandbox;

  @Schema(example = "2016-10-19T08:23:54.000Z")
  private LocalDateTime startTime;

  /**
   * The current training level's solution text, set only when that level is a training level and
   * its solution has been taken; {@code null} otherwise. Despite its name, this does not hold a
   * boolean sign.
   */
  @Schema(
      description = "Solution text already revealed for the current training level, if any.",
      example = "Scan the target with nmap and read the open ports.")
  private String takenSolution;

  /** Hints already taken in the current level; empty when a run is newly created. */
  private List<TakenHintDTO> takenHints = new ArrayList<>();

  @Schema(
      description =
          "True when sandboxes come from the sandbox definition locally instead of from a pool.",
      example = "true")
  private boolean localEnvironment;

  @Schema(example = "2")
  private Long sandboxDefinitionId;

  @Schema(example = "true")
  private boolean backwardMode;

  @Schema(example = "true")
  private boolean isLevelAnswered;

  /**
   * Appends the given hint to the list of hints taken so far.
   *
   * @param takenHintDTO the {@link TakenHintDTO} to append
   */
  public void addTakenHint(TakenHintDTO takenHintDTO) {
    this.takenHints.add(takenHintDTO);
  }
}
