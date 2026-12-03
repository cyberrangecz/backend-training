package cz.cyberrange.platform.training.service.unit.facade;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import cz.cyberrange.platform.training.api.dto.CorrectAnswerDTO;
import cz.cyberrange.platform.training.api.dto.IsCorrectAnswerDTO;
import cz.cyberrange.platform.training.api.dto.QuestionCorrectAnswerDTO;
import cz.cyberrange.platform.training.api.dto.UserRefDTO;
import cz.cyberrange.platform.training.api.dto.run.AccessTrainingRunDTO;
import cz.cyberrange.platform.training.api.dto.run.TraineeSandboxDTO;
import cz.cyberrange.platform.training.api.dto.run.TrainingRunBasicDTO;
import cz.cyberrange.platform.training.api.enums.LevelType;
import cz.cyberrange.platform.training.api.enums.SandboxAccessState;
import cz.cyberrange.platform.training.api.exceptions.EntityConflictException;
import cz.cyberrange.platform.training.api.exceptions.EntityErrorDetail;
import cz.cyberrange.platform.training.api.exceptions.MicroserviceApiException;
import cz.cyberrange.platform.training.api.exceptions.errors.PythonApiError;
import cz.cyberrange.platform.training.api.responses.SandboxAnswersInfo;
import cz.cyberrange.platform.training.api.responses.VariantAnswer;
import cz.cyberrange.platform.training.persistence.model.AbstractLevel;
import cz.cyberrange.platform.training.persistence.model.AssessmentLevel;
import cz.cyberrange.platform.training.persistence.model.Hint;
import cz.cyberrange.platform.training.persistence.model.HintInfo;
import cz.cyberrange.platform.training.persistence.model.InfoLevel;
import cz.cyberrange.platform.training.persistence.model.TrainingDefinition;
import cz.cyberrange.platform.training.persistence.model.TrainingInstance;
import cz.cyberrange.platform.training.persistence.model.TrainingLevel;
import cz.cyberrange.platform.training.persistence.model.TrainingRun;
import cz.cyberrange.platform.training.persistence.model.UserRef;
import cz.cyberrange.platform.training.persistence.model.enums.QuestionType;
import cz.cyberrange.platform.training.persistence.model.question.ExtendedMatchingOption;
import cz.cyberrange.platform.training.persistence.model.question.ExtendedMatchingStatement;
import cz.cyberrange.platform.training.persistence.model.question.Question;
import cz.cyberrange.platform.training.persistence.model.question.QuestionChoice;
import cz.cyberrange.platform.training.persistence.util.TestDataFactory;
import cz.cyberrange.platform.training.service.enums.RoleTypeSecurity;
import cz.cyberrange.platform.training.service.facade.TrainingRunFacade;
import cz.cyberrange.platform.training.service.mapping.mapstruct.*;
import cz.cyberrange.platform.training.service.services.BackgroundSandboxCleanup;
import cz.cyberrange.platform.training.service.services.SecurityService;
import cz.cyberrange.platform.training.service.services.TraineeSandboxService;
import cz.cyberrange.platform.training.service.services.TraineeSandboxService.SandboxPreparation;
import cz.cyberrange.platform.training.service.services.TraineeSandboxService.SandboxReadiness;
import cz.cyberrange.platform.training.service.services.TrainingRunService;
import cz.cyberrange.platform.training.service.services.UserService;
import cz.cyberrange.platform.training.service.services.api.AnswersStorageApiService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockitoAnnotations;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(
    classes = {
      TestDataFactory.class,
      EnumMapperImpl.class,
      TrainingDefinitionMapperImpl.class,
      LevelMapperImpl.class,
      HintMapperImpl.class,
      TrainingRunMapperImpl.class,
      QuestionMapperImpl.class,
      MitreTechniqueMapperImpl.class
    })
public class TrainingRunFacadeTest {

  @Autowired TrainingRunMapperImpl trainingRunMapper;
  @Autowired LevelMapper levelMapper;
  @Autowired HintMapperImpl hintMapper;
  @Autowired TestDataFactory testDataFactory;

  private TrainingRunFacade trainingRunFacade;

  @MockitoBean private TrainingRunService trainingRunService;
  @MockitoBean private SecurityService securityService;
  @MockitoBean private UserService userService;
  @MockitoBean private AnswersStorageApiService answersStorageApiService;
  @MockitoBean private TraineeSandboxService traineeSandboxService;
  @MockitoBean private BackgroundSandboxCleanup backgroundSandboxCleanup;

  private TrainingRun trainingRun1, trainingRun2;
  private Hint hint;
  private TrainingLevel trainingLevel;
  private InfoLevel infoLevel;
  private AssessmentLevel assessmentLevel;
  private UserRefDTO participantRefDTO;
  private UserRef participant;
  private TrainingInstance trainingInstance;
  private TrainingDefinition trainingDefinition;

  @BeforeEach
  public void init() {
    MockitoAnnotations.openMocks(this);
    trainingRunFacade =
        new TrainingRunFacade(
            trainingRunService,
            answersStorageApiService,
            securityService,
            userService,
            trainingRunMapper,
            levelMapper,
            hintMapper,
            traineeSandboxService,
            backgroundSandboxCleanup);

    participant = new UserRef();
    participant.setUserRefId(5L);
    participant.setId(1L);

    trainingRun1 = testDataFactory.getRunningRun();
    trainingRun1.setId(1L);
    trainingRun1.setParticipantRef(participant);

    hint = testDataFactory.getHint1();
    hint.setId(1L);

    participantRefDTO = new UserRefDTO();
    participantRefDTO.setUserRefSub("mail@test.cz");
    participantRefDTO.setUserRefId(2L);

    trainingRun2 = testDataFactory.getFinishedRun();
    trainingRun2.setId(2L);

    trainingDefinition = testDataFactory.getReleasedDefinition();
    trainingDefinition.setId(1L);

    trainingLevel = testDataFactory.getPenalizedLevel();
    trainingLevel.setId(1L);
    trainingLevel.setTrainingDefinition(trainingDefinition);
    trainingLevel.setOrder(0);
    trainingRun1.setCurrentLevel(trainingLevel);

    assessmentLevel = testDataFactory.getTest();
    assessmentLevel.setId(2L);
    assessmentLevel.setOrder(1);
    assessmentLevel.setTrainingDefinition(trainingDefinition);

    infoLevel = testDataFactory.getInfoLevel1();
    infoLevel.setId(3L);
    infoLevel.setOrder(2);
    infoLevel.setTrainingDefinition(trainingDefinition);

    trainingInstance = testDataFactory.getConcludedInstance();
    trainingInstance.setId(1L);
    trainingInstance.setTrainingDefinition(trainingDefinition);
    trainingRun1.setTrainingInstance(trainingInstance);
  }

  @Test
  public void findTrainingRunById() {
    given(trainingRunService.findById(any(Long.class))).willReturn(trainingRun1);
    given(userService.getUserRefDTOByUserRefId(anyLong())).willReturn(participantRefDTO);
    trainingRunFacade.findById(trainingRun1.getId());
    then(trainingRunService).should().findById(trainingRun1.getId());
  }

  @Test
  public void isCorrectAnswerBeforeSolutionTaken() {
    given(trainingRunService.isCorrectAnswer(trainingRun1.getId(), "answer")).willReturn(true);
    given(trainingRunService.getRemainingAttempts(trainingRun1.getId())).willReturn(1);
    IsCorrectAnswerDTO correctAnswerDTO =
        trainingRunFacade.isCorrectAnswer(trainingRun1.getId(), "answer");
    assertTrue(correctAnswerDTO.isCorrect());
    assertEquals(1, correctAnswerDTO.getRemainingAttempts());
  }

  @Test
  public void isCorrectAnswerAfterSolutionTaken() {
    given(trainingRunService.isCorrectAnswer(trainingRun1.getId(), "answer")).willReturn(false);
    IsCorrectAnswerDTO correctAnswerDTO =
        trainingRunFacade.isCorrectAnswer(trainingRun1.getId(), "answer");
    assertFalse(correctAnswerDTO.isCorrect());
    assertEquals(0, correctAnswerDTO.getRemainingAttempts());
  }

  @Test
  public void accessTrainingRun() {
    given(trainingRunService.getTrainingInstanceForParticularAccessToken(anyString()))
        .willReturn(trainingInstance);
    given(securityService.getUserRefIdFromUserAndGroup()).willReturn(1L);
    given(trainingRunService.findRunningTrainingRunOfUser(anyString(), anyLong()))
        .willReturn(Optional.empty());
    given(trainingRunService.createTrainingRun(trainingInstance, 1L)).willReturn(trainingRun1);
    trainingRunFacade.accessTrainingRun("password");
    then(trainingRunService)
        .should()
        .trAcquisitionLockToPreventManyRequestsFromSameUser(
            1l, trainingInstance.getId(), "password");
    then(trainingRunService).should().createTrainingRun(trainingInstance, 1L);
  }

  @Test
  public void accessRunningTrainingRun() {
    given(trainingRunService.getTrainingInstanceForParticularAccessToken(anyString()))
        .willReturn(trainingInstance);
    given(securityService.getUserRefIdFromUserAndGroup()).willReturn(1L);
    given(trainingRunService.findRunningTrainingRunOfUser(anyString(), anyLong()))
        .willReturn(Optional.of(trainingRun1));
    given(trainingRunService.resumeTrainingRun(anyLong())).willReturn(trainingRun1);
    given(traineeSandboxService.findReadinessOfAllocatedSandbox(trainingRun1))
        .willReturn(SandboxReadiness.READY);
    trainingRunFacade.accessTrainingRun("password");
    then(trainingRunService).should().resumeTrainingRun(anyLong());
  }

  @Test
  public void accessTrainingRunWithCompletedRunReturnsItWithoutCreatingRun() {
    given(trainingRunService.getTrainingInstanceForParticularAccessToken(anyString()))
        .willReturn(trainingInstance);
    given(securityService.getUserRefIdFromUserAndGroup()).willReturn(1L);
    given(trainingRunService.findRunningTrainingRunOfUser(anyString(), anyLong()))
        .willReturn(Optional.empty());
    given(trainingRunService.findLatestCompletedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.of(trainingRun1));

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    assertTrue(result.isRunCompleted());
    assertEquals(trainingRun1.getId(), result.getTrainingRunID());
    assertNull(result.getAbstractLevelDTO());
    then(trainingRunService).should(never()).createTrainingRun(any(), anyLong());
    then(trainingRunService).should(never()).assignSandbox(any(), anyLong());
  }

  @Test
  public void accessTrainingRunPrefersRunningRunOverCompletedRun() {
    given(trainingRunService.getTrainingInstanceForParticularAccessToken(anyString()))
        .willReturn(trainingInstance);
    given(securityService.getUserRefIdFromUserAndGroup()).willReturn(1L);
    given(trainingRunService.findRunningTrainingRunOfUser(anyString(), anyLong()))
        .willReturn(Optional.of(trainingRun1));
    given(trainingRunService.resumeTrainingRun(anyLong())).willReturn(trainingRun1);
    given(traineeSandboxService.findReadinessOfAllocatedSandbox(trainingRun1))
        .willReturn(SandboxReadiness.READY);

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    assertFalse(result.isRunCompleted());
    then(trainingRunService).should(never()).findLatestCompletedTrainingRunOfUser(any(), any());
  }

  @Test
  public void accessTrainingRunWithCompletedRunDescribesTheInstance() {
    trainingInstance.setLocalEnvironment(true);
    trainingInstance.setShowStepperBar(true);
    trainingInstance.setBackwardMode(true);
    given(trainingRunService.getTrainingInstanceForParticularAccessToken(anyString()))
        .willReturn(trainingInstance);
    given(securityService.getUserRefIdFromUserAndGroup()).willReturn(1L);
    given(trainingRunService.findUnfinishedTrainingRunOfUser(anyString(), anyLong()))
        .willReturn(Optional.empty());
    given(trainingRunService.findLatestCompletedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.of(trainingRun1));

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    assertEquals(trainingInstance.getId(), result.getInstanceId());
    assertEquals(trainingDefinition.getId(), result.getDefinitionId());
    assertEquals(trainingInstance.getTitle(), result.getTrainingInstanceTitle());
    assertTrue(result.isShowStepperBar());
    assertTrue(result.isBackwardMode());
    assertTrue(result.isLocalEnvironment());
    assertNull(result.getSandboxState());
    assertNull(result.getActiveSandboxes());
  }

  @Test
  public void accessTrainingRunWithOwnSandboxAndCompletedRunReturnsItWithoutAllocating() {
    givenTraineeAllocation();
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.empty());
    given(trainingRunService.findLatestCompletedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.of(trainingRun1));

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    assertTrue(result.isRunCompleted());
    assertEquals(trainingRun1.getId(), result.getTrainingRunID());
    then(traineeSandboxService).should(never()).canProvideSandbox(anyString(), any());
    then(trainingRunService).should(never()).createTrainingRun(any(), anyLong());
  }

  @Test
  public void accessTrainingRunAllocatesOwnSandbox() {
    List<TraineeSandboxDTO> ownSandboxes = List.of(new TraineeSandboxDTO());
    givenTraineeAllocation();
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.empty());
    given(traineeSandboxService.canProvideSandbox("sub", trainingInstance.getPoolId()))
        .willReturn(true);
    given(trainingRunService.createTrainingRun(trainingInstance, 1L)).willReturn(trainingRun1);
    given(traineeSandboxService.prepareSandbox(trainingRun1, "sub"))
        .willReturn(new SandboxPreparation(SandboxReadiness.PREPARING, false));
    given(traineeSandboxService.findOwnSandboxes("sub")).willReturn(ownSandboxes);

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    then(traineeSandboxService).should().lockUser(1L);
    then(trainingRunService)
        .should()
        .trAcquisitionLockToPreventManyRequestsFromSameUser(
            1L, trainingInstance.getId(), "password");
    then(traineeSandboxService).should().prepareSandbox(trainingRun1, "sub");
    then(trainingRunService).should(never()).auditTrainingRunStarted(any(TrainingRun.class));
    assertEquals(trainingRun1.getId(), result.getTrainingRunID());
    assertNull(result.getAbstractLevelDTO());
    assertFalse(result.isAllowAllocate());
    assertEquals(ownSandboxes, result.getActiveSandboxes());
  }

  @Test
  public void accessTrainingRunKeepsAllocationWhenListingSandboxesFails() {
    givenTraineeAllocation();
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.empty());
    given(traineeSandboxService.canProvideSandbox("sub", trainingInstance.getPoolId()))
        .willReturn(true);
    given(trainingRunService.createTrainingRun(trainingInstance, 1L)).willReturn(trainingRun1);
    given(traineeSandboxService.prepareSandbox(trainingRun1, "sub"))
        .willReturn(new SandboxPreparation(SandboxReadiness.PREPARING, false));
    given(traineeSandboxService.findOwnSandboxes("sub"))
        .willThrow(
            new MicroserviceApiException(
                HttpStatus.BAD_GATEWAY, PythonApiError.of("Sandbox service is down.")));

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    then(traineeSandboxService).should().prepareSandbox(trainingRun1, "sub");
    then(trainingRunService)
        .should(never())
        .deleteTrAcquisitionLockToPreventManyRequestsFromSameUser(anyLong(), anyLong());
    assertTrue(result.getActiveSandboxes().isEmpty());
  }

  @Test
  public void accessTrainingRunWithActiveSandboxElsewhere() {
    givenTraineeAllocation();
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.empty());
    given(traineeSandboxService.canProvideSandbox("sub", trainingInstance.getPoolId()))
        .willReturn(false);

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    then(trainingRunService).should(never()).createTrainingRun(any(), anyLong());
    then(traineeSandboxService).should(never()).prepareSandbox(any(), anyString());
    assertNull(result.getTrainingRunID());
    assertFalse(result.isAllowAllocate());
  }

  @Test
  public void accessTrainingRunWhileOwnSandboxIsBuilt() {
    givenTraineeAllocation();
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.of(trainingRun1));
    given(traineeSandboxService.prepareSandbox(trainingRun1, "sub"))
        .willReturn(new SandboxPreparation(SandboxReadiness.PREPARING, false));

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    then(trainingRunService).should(never()).resumeTrainingRun(anyLong());
    assertEquals(trainingRun1.getId(), result.getTrainingRunID());
    assertNull(result.getAbstractLevelDTO());
    assertFalse(result.isAllowAllocate());
  }

  @Test
  public void accessTrainingRunStartsRunOnFirstOwnSandbox() {
    givenTraineeAllocation();
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.of(trainingRun1));
    given(traineeSandboxService.prepareSandbox(trainingRun1, "sub"))
        .willReturn(new SandboxPreparation(SandboxReadiness.FIRST_READY, false));

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    then(trainingRunService).should().auditTrainingRunStarted(trainingRun1);
    then(trainingRunService).should(never()).resumeTrainingRun(anyLong());
    assertNotNull(result.getAbstractLevelDTO());
    assertTrue(result.isAllowAllocate());
  }

  @Test
  public void accessTrainingRunResumesRunInReadyOwnSandbox() {
    givenTraineeAllocation();
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.of(trainingRun1));
    given(traineeSandboxService.prepareSandbox(trainingRun1, "sub"))
        .willReturn(new SandboxPreparation(SandboxReadiness.READY, false));
    given(trainingRunService.resumeTrainingRun(trainingRun1.getId())).willReturn(trainingRun1);

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    then(trainingRunService).should().resumeTrainingRun(trainingRun1.getId());
    then(trainingRunService).should(never()).auditTrainingRunStarted(any(TrainingRun.class));
    assertNotNull(result.getAbstractLevelDTO());
  }

  @Test
  public void accessTrainingRunStartsNoRunAfterInstanceEnded() {
    givenTraineeAllocation();
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.empty());
    given(trainingRunService.findLatestCompletedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.empty());
    willThrow(instanceEnded())
        .given(trainingRunService)
        .checkTrainingInstanceNotEnded(trainingInstance);

    assertThrows(
        EntityConflictException.class, () -> trainingRunFacade.accessTrainingRun("password"));

    then(trainingRunService).should(never()).createTrainingRun(any(), anyLong());
    then(traineeSandboxService).should(never()).prepareSandbox(any(), anyString());
  }

  @Test
  public void accessTrainingRunResumesNoRunAfterInstanceEnded() {
    givenTraineeAllocation();
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.of(trainingRun1));
    willThrow(instanceEnded()).given(trainingRunService).checkTrainingRunResumable(trainingRun1);

    assertThrows(
        EntityConflictException.class, () -> trainingRunFacade.accessTrainingRun("password"));

    then(traineeSandboxService).should(never()).prepareSandbox(any(), anyString());
  }

  @Test
  public void accessTrainingRunStartsNoManagedRunAfterInstanceEnded() {
    given(trainingRunService.getTrainingInstanceForParticularAccessToken(anyString()))
        .willReturn(trainingInstance);
    given(securityService.getUserRefIdFromUserAndGroup()).willReturn(1L);
    given(trainingRunService.findRunningTrainingRunOfUser(anyString(), anyLong()))
        .willReturn(Optional.empty());
    given(trainingRunService.findLatestCompletedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.empty());
    willThrow(instanceEnded())
        .given(trainingRunService)
        .checkTrainingInstanceNotEnded(trainingInstance);

    assertThrows(
        EntityConflictException.class, () -> trainingRunFacade.accessTrainingRun("password"));

    then(trainingRunService)
        .should(never())
        .trAcquisitionLockToPreventManyRequestsFromSameUser(anyLong(), anyLong(), anyString());
    then(trainingRunService).should(never()).createTrainingRun(any(), anyLong());
  }

  @Test
  public void accessTrainingRunInGraceShowsResultsOfFinishedRunOnOwnPath() {
    givenTraineeAllocation();
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.empty());
    trainingRun2.setTrainingInstance(trainingInstance);
    given(trainingRunService.findLatestCompletedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.of(trainingRun2));

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    assertTrue(result.isRunCompleted());
    assertNull(result.getSandboxState());
    then(trainingRunService).should(never()).checkTrainingInstanceNotEnded(any());
    then(traineeSandboxService).should().removeSandboxOfFinishedRun(trainingRun2);
  }

  @Test
  public void accessTrainingRunWithBlockedOwnSandboxNamesTheBlockingSandbox() {
    TraineeSandboxDTO blockingSandbox = new TraineeSandboxDTO();
    blockingSandbox.setTrainingInstanceTitle("Other training");
    blockingSandbox.setBuilding(true);
    givenTraineeAllocation();
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.empty());
    given(traineeSandboxService.canProvideSandbox("sub", trainingInstance.getPoolId()))
        .willReturn(false);
    given(traineeSandboxService.findBlockingSandbox("sub"))
        .willReturn(Optional.of(blockingSandbox));

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    assertEquals(SandboxAccessState.BLOCKED, result.getSandboxState());
    assertEquals(blockingSandbox, result.getBlockingSandbox());
  }

  @Test
  public void accessTrainingRunWithReplacedOwnSandboxSaysSo() {
    givenTraineeAllocation();
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.of(trainingRun1));
    given(traineeSandboxService.prepareSandbox(trainingRun1, "sub"))
        .willReturn(new SandboxPreparation(SandboxReadiness.PREPARING, true));

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    assertEquals(SandboxAccessState.REPLACED, result.getSandboxState());
    assertNull(result.getAbstractLevelDTO());
  }

  @Test
  public void accessTrainingRunInReadyOwnSandboxCarriesTakenHintsAndSolution() {
    givenTraineeAllocation();
    trainingRun1.setSolutionTaken(true);
    trainingRun1.addHintInfo(new HintInfo(trainingLevel.getId(), 1L, "Hint title", "Hint text", 0));
    trainingRun1.addHintInfo(new HintInfo(trainingLevel.getId() + 10, 2L, "Other", "Other", 0));
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.of(trainingRun1));
    given(traineeSandboxService.prepareSandbox(trainingRun1, "sub"))
        .willReturn(new SandboxPreparation(SandboxReadiness.READY, false));
    given(trainingRunService.resumeTrainingRun(trainingRun1.getId())).willReturn(trainingRun1);

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    assertEquals(trainingLevel.getSolution(), result.getTakenSolution());
    assertEquals(1, result.getTakenHints().size());
    assertEquals("Hint title", result.getTakenHints().get(0).getTitle());
    assertEquals(SandboxAccessState.READY, result.getSandboxState());
  }

  @Test
  public void accessTrainingRunInManagedPoolCarriesTakenHintsAndSandboxState() {
    given(trainingRunService.getTrainingInstanceForParticularAccessToken(anyString()))
        .willReturn(trainingInstance);
    given(securityService.getUserRefIdFromUserAndGroup()).willReturn(1L);
    trainingRun1.addHintInfo(new HintInfo(trainingLevel.getId(), 1L, "Hint title", "Hint text", 0));
    given(trainingRunService.findRunningTrainingRunOfUser(anyString(), anyLong()))
        .willReturn(Optional.of(trainingRun1));
    given(trainingRunService.resumeTrainingRun(anyLong())).willReturn(trainingRun1);
    given(traineeSandboxService.findReadinessOfAllocatedSandbox(trainingRun1))
        .willReturn(SandboxReadiness.NONE);

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    assertEquals(1, result.getTakenHints().size());
    assertEquals(SandboxAccessState.MISSING, result.getSandboxState());
  }

  @Test
  public void accessTrainingRunInLocalEnvironmentResumesTheRunWithoutSandbox() {
    trainingInstance.setLocalEnvironment(true);
    given(trainingRunService.getTrainingInstanceForParticularAccessToken(anyString()))
        .willReturn(trainingInstance);
    given(securityService.getUserRefIdFromUserAndGroup()).willReturn(1L);
    given(trainingRunService.findUnfinishedTrainingRunOfUser("password", 1L))
        .willReturn(Optional.of(trainingRun1));
    given(trainingRunService.resumeTrainingRun(anyLong())).willReturn(trainingRun1);

    AccessTrainingRunDTO result = trainingRunFacade.accessTrainingRun("password");

    then(trainingRunService).should().resumeTrainingRun(trainingRun1.getId());
    then(trainingRunService).should(never()).findRunningTrainingRunOfUser(anyString(), anyLong());
    assertNull(result.getSandboxState());
  }

  @Test
  public void resumeTrainingRunReplacesMissingSandboxOfOwnRun() {
    givenResumeWithTraineeAllocation(SandboxReadiness.NONE);
    given(securityService.getUserRefIdFromUserAndGroup()).willReturn(participant.getUserRefId());
    given(securityService.getOidcSub()).willReturn("sub");
    given(traineeSandboxService.prepareSandbox(trainingRun1, "sub"))
        .willReturn(new SandboxPreparation(SandboxReadiness.PREPARING, true));

    AccessTrainingRunDTO result = trainingRunFacade.resumeTrainingRun(trainingRun1.getId());

    assertEquals(SandboxAccessState.REPLACED, result.getSandboxState());
    assertNull(result.getAbstractLevelDTO());
    assertFalse(result.isAllowAllocate());
    then(traineeSandboxService).should(never()).refreshSandbox(any());
  }

  @Test
  public void resumeTrainingRunOfAnotherTraineeOnlyRefreshesSandbox() {
    givenResumeWithTraineeAllocation(SandboxReadiness.NONE);
    given(securityService.getUserRefIdFromUserAndGroup())
        .willReturn(participant.getUserRefId() + 1);

    AccessTrainingRunDTO result = trainingRunFacade.resumeTrainingRun(trainingRun1.getId());

    assertEquals(SandboxAccessState.MISSING, result.getSandboxState());
    then(traineeSandboxService).should(never()).prepareSandbox(any(), anyString());
  }

  private static EntityConflictException instanceEnded() {
    return new EntityConflictException(
        new EntityErrorDetail(TrainingInstance.class, "id", Long.class, 1L, "ended"));
  }

  @Test
  public void resumeTrainingRunWithoutOwnSandbox() {
    givenResumeWithTraineeAllocation(SandboxReadiness.NONE);

    AccessTrainingRunDTO result = trainingRunFacade.resumeTrainingRun(trainingRun1.getId());

    then(traineeSandboxService).should().lockUser(participant.getUserRefId());
    then(traineeSandboxService).should().reload(trainingRun1);
    then(trainingRunService).should().checkTrainingRunResumable(trainingRun1);
    then(trainingRunService).should(never()).resumeTrainingRun(anyLong());
    assertNull(result.getAbstractLevelDTO());
    assertTrue(result.isAllowAllocate());
    assertEquals(SandboxAccessState.MISSING, result.getSandboxState());
  }

  @Test
  public void resumeTrainingRunWhileOwnSandboxIsBuilt() {
    givenResumeWithTraineeAllocation(SandboxReadiness.PREPARING);

    AccessTrainingRunDTO result = trainingRunFacade.resumeTrainingRun(trainingRun1.getId());

    assertNull(result.getAbstractLevelDTO());
    assertFalse(result.isAllowAllocate());
  }

  @Test
  public void resumeTrainingRunStartsRunOnFirstOwnSandbox() {
    givenResumeWithTraineeAllocation(SandboxReadiness.FIRST_READY);

    AccessTrainingRunDTO result = trainingRunFacade.resumeTrainingRun(trainingRun1.getId());

    then(trainingRunService).should().auditTrainingRunStarted(trainingRun1);
    then(trainingRunService).should(never()).resumeTrainingRun(anyLong());
    assertNotNull(result.getAbstractLevelDTO());
  }

  @Test
  public void finishTrainingRunRemovesOwnSandbox() {
    given(trainingRunService.finishTrainingRun(trainingRun1.getId())).willReturn(trainingRun1);
    given(traineeSandboxService.isEnabledFor(trainingInstance)).willReturn(true);

    trainingRunFacade.finishTrainingRun(trainingRun1.getId());

    then(traineeSandboxService).should().removeSandboxOfFinishedRun(trainingRun1);
  }

  private void givenResumeWithTraineeAllocation(SandboxReadiness readiness) {
    given(traineeSandboxService.isEnabled()).willReturn(true);
    given(traineeSandboxService.isEnabledFor(trainingInstance)).willReturn(true);
    given(trainingRunService.findById(trainingRun1.getId())).willReturn(trainingRun1);
    given(traineeSandboxService.refreshSandbox(trainingRun1)).willReturn(readiness);
  }

  @Test
  public void findOwnSandboxesWhenTraineeAllocationDisabled() {
    assertTrue(trainingRunFacade.findOwnSandboxes().isEmpty());
    then(traineeSandboxService).should(never()).findOwnSandboxes(anyString());
  }

  private void givenTraineeAllocation() {
    given(trainingRunService.getTrainingInstanceForParticularAccessToken("password"))
        .willReturn(trainingInstance);
    given(securityService.getUserRefIdFromUserAndGroup()).willReturn(1L);
    given(securityService.getOidcSub()).willReturn("sub");
    given(traineeSandboxService.isEnabled()).willReturn(true);
    given(traineeSandboxService.isEnabledFor(trainingInstance)).willReturn(true);
    trainingInstance.setEndTime(LocalDateTime.now(Clock.systemUTC()).plusHours(1));
  }

  @Test
  public void deleteTrainingRun() {
    given(trainingRunService.deleteTrainingRun(trainingRun1.getId(), true, true))
        .willReturn(trainingRun1);
    trainingRunFacade.deleteTrainingRun(trainingRun1.getId(), true);
    then(trainingRunService).should().deleteTrainingRun(trainingRun1.getId(), true, true);
  }

  @Test
  public void deleteTrainingRunAsksForRemovalOfItsSandbox() {
    trainingRun1.setSandboxInstanceAllocationId(7);
    given(trainingRunService.deleteTrainingRun(trainingRun1.getId(), true, true))
        .willReturn(trainingRun1);

    trainingRunFacade.deleteTrainingRun(trainingRun1.getId(), true);

    then(backgroundSandboxCleanup)
        .should()
        .requestRemoval(eq(trainingRun1.getId()), eq(7), any(BooleanSupplier.class));
  }

  @Test
  public void deleteTrainingRunKeepsSandboxHeldByAnotherRun() {
    trainingRun1.setSandboxInstanceAllocationId(7);
    given(trainingRunService.deleteTrainingRun(trainingRun1.getId(), true, true))
        .willReturn(trainingRun1);
    given(trainingRunService.isAllocationUnitHeldByAnotherRun(7, trainingRun1.getId()))
        .willReturn(true);

    trainingRunFacade.deleteTrainingRun(trainingRun1.getId(), true);

    then(backgroundSandboxCleanup).shouldHaveNoInteractions();
  }

  @Test
  public void deleteTrainingRunLetsTheCleanupAskWhetherAnotherRunHoldsTheSandbox() {
    trainingRun1.setSandboxInstanceAllocationId(7);
    given(trainingRunService.deleteTrainingRun(trainingRun1.getId(), true, true))
        .willReturn(trainingRun1);
    given(trainingRunService.isAllocationUnitHeldByAnotherRun(7, trainingRun1.getId()))
        .willReturn(false, true);

    trainingRunFacade.deleteTrainingRun(trainingRun1.getId(), true);

    ArgumentCaptor<BooleanSupplier> heldByAnotherRun =
        ArgumentCaptor.forClass(BooleanSupplier.class);
    then(backgroundSandboxCleanup)
        .should()
        .requestRemoval(eq(trainingRun1.getId()), eq(7), heldByAnotherRun.capture());
    assertTrue(heldByAnotherRun.getValue().getAsBoolean());
  }

  @Test
  public void getNextLevel() {
    given(trainingRunService.moveToNextLevel(trainingRun1.getId())).willReturn(trainingRun1);
    trainingRunFacade.getNextLevel(trainingRun1.getId());
    then(trainingRunService).should().moveToNextLevel(trainingRun1.getId());
  }

  @Test
  public void getHint() {
    given(trainingRunService.getHint(anyLong(), anyLong())).willReturn(hint);
    trainingRunFacade.getHint(1L, 1L);
    then(trainingRunService).should().getHint(1L, 1L);
  }

  @Test
  public void getSolution() {
    given(trainingRunService.getSolution(1L)).willReturn("game solution");
    trainingRunFacade.getSolution(trainingRun1.getId());
    then(trainingRunService).should().getSolution(1L);
  }

  @Test
  public void finishTrainingRun() {
    given(trainingRunService.finishTrainingRun(trainingRun1.getId())).willReturn(trainingRun1);
    trainingRunFacade.finishTrainingRun(trainingRun1.getId());
    then(trainingRunService).should().finishTrainingRun(trainingRun1.getId());
  }

  @Test
  public void getParticipant() {
    given(trainingRunService.findById(trainingRun1.getId())).willReturn(trainingRun1);
    given(userService.getUserRefDTOByUserRefId(participant.getUserRefId()))
        .willReturn(participantRefDTO);
    UserRefDTO foundParticipantRefDTO = trainingRunFacade.getParticipant(trainingRun1.getId());
    assertEquals(participantRefDTO, foundParticipantRefDTO);
  }

  @Test
  public void getCorrectAnswers() {
    TrainingLevel trainingLevelVariantAnswer = testDataFactory.getNonPenalizedLevel();
    trainingLevelVariantAnswer.setId(6L);
    trainingLevelVariantAnswer.setVariantAnswers(true);
    trainingLevelVariantAnswer.setAnswerVariableName("username");
    trainingLevelVariantAnswer.setAnswer(null);
    VariantAnswer variantAnswer = new VariantAnswer();
    variantAnswer.setAnswerVariableName("username");
    variantAnswer.setAnswerContent("john");
    SandboxAnswersInfo sandboxAnswersInfo = new SandboxAnswersInfo();
    sandboxAnswersInfo.setSandboxRefId(trainingRun1.getSandboxInstanceRefId());
    sandboxAnswersInfo.setVariantAnswers(new ArrayList<>(List.of(variantAnswer)));

    QuestionChoice correctChoice = new QuestionChoice();
    correctChoice.setText("22");
    correctChoice.setCorrect(true);
    QuestionChoice wrongChoice = new QuestionChoice();
    wrongChoice.setText("23");
    Question multipleChoice = new Question();
    multipleChoice.setId(11L);
    multipleChoice.setText("Which port does SSH listen on by default?");
    multipleChoice.setQuestionType(QuestionType.MCQ);
    multipleChoice.setChoices(new ArrayList<>(List.of(correctChoice, wrongChoice)));
    ExtendedMatchingOption option = new ExtendedMatchingOption();
    option.setText("22");
    ExtendedMatchingStatement statement = new ExtendedMatchingStatement();
    statement.setText("SSH");
    statement.setExtendedMatchingOption(option);
    Question extendedMatching = new Question();
    extendedMatching.setId(12L);
    extendedMatching.setText("Match services with their ports.");
    extendedMatching.setQuestionType(QuestionType.EMI);
    extendedMatching.setOrder(1);
    extendedMatching.setExtendedMatchingStatements(new ArrayList<>(List.of(statement)));
    assessmentLevel.setQuestions(new ArrayList<>(List.of(multipleChoice, extendedMatching)));

    List<AbstractLevel> levels =
        new ArrayList<>(
            List.of(trainingLevel, infoLevel, assessmentLevel, trainingLevelVariantAnswer));
    given(trainingRunService.findByIdWithLevel(trainingRun1.getId())).willReturn(trainingRun1);
    given(trainingRunService.getLevels(trainingDefinition.getId())).willReturn(levels);
    given(answersStorageApiService.getAnswersBySandboxId(trainingRun1.getSandboxInstanceRefId()))
        .willReturn(sandboxAnswersInfo);
    List<CorrectAnswerDTO> correctAnswers =
        trainingRunFacade.getCorrectAnswers(trainingRun1.getId());

    assertEquals(3, correctAnswers.size());
    assertTrue(
        correctAnswers.containsAll(
            List.of(
                getCorrectAnswerDTO(trainingLevel, null),
                getCorrectAnswerDTO(
                    trainingLevelVariantAnswer, variantAnswer.getAnswerContent()))));
    CorrectAnswerDTO assessmentAnswers = correctAnswers.get(1);
    assertEquals(assessmentLevel.getId(), assessmentAnswers.getLevelId());
    assertEquals(LevelType.ASSESSMENT_LEVEL, assessmentAnswers.getLevelType());
    assertEquals(
        List.of(List.of("22"), List.of("SSH -> 22")),
        assessmentAnswers.getQuestionCorrectAnswers().stream()
            .map(QuestionCorrectAnswerDTO::getCorrectAnswers)
            .toList());
  }

  @Test
  public void getCorrectAnswersLeavesOutQuestionnaires() {
    AssessmentLevel questionnaire = testDataFactory.getQuestionnaire();
    questionnaire.setId(7L);
    given(trainingRunService.findByIdWithLevel(trainingRun1.getId())).willReturn(trainingRun1);
    given(trainingRunService.getLevels(trainingDefinition.getId()))
        .willReturn(new ArrayList<>(List.of(trainingLevel, questionnaire)));

    List<CorrectAnswerDTO> correctAnswers =
        trainingRunFacade.getCorrectAnswers(trainingRun1.getId());

    assertEquals(List.of(getCorrectAnswerDTO(trainingLevel, null)), correctAnswers);
  }

  private CorrectAnswerDTO getCorrectAnswerDTO(
      TrainingLevel trainingLevel, String correctVariantAnswer) {
    CorrectAnswerDTO answerDTO = new CorrectAnswerDTO();
    answerDTO.setLevelId(trainingLevel.getId());
    answerDTO.setLevelTitle(trainingLevel.getTitle());
    answerDTO.setLevelOrder(trainingLevel.getOrder());
    answerDTO.setLevelType(LevelType.TRAINING_LEVEL);
    answerDTO.setCorrectAnswer(
        correctVariantAnswer == null ? trainingLevel.getAnswer() : correctVariantAnswer);
    answerDTO.setVariableName(trainingLevel.getAnswerVariableName());
    return answerDTO;
  }

  @Test
  public void findTrainingRunsByIdsAsPrivilegedCallerReturnsUnmaskedSandboxReference() {
    trainingRun1.setSandboxInstanceRefId("sandbox-own-instance");
    UserRef otherParticipant = new UserRef();
    otherParticipant.setId(2L);
    otherParticipant.setUserRefId(77L);
    trainingRun2.setParticipantRef(otherParticipant);
    trainingRun2.setSandboxInstanceRefId("sandbox-other-instance");
    List<Long> ids = List.of(trainingRun1.getId(), trainingRun2.getId());

    given(trainingRunService.findAllByIds(ids)).willReturn(List.of(trainingRun1, trainingRun2));
    given(securityService.hasRole(RoleTypeSecurity.ROLE_TRAINING_ADMINISTRATOR)).willReturn(true);
    given(securityService.getUserRefIdFromUserAndGroup()).willReturn(participant.getUserRefId());

    List<TrainingRunBasicDTO> result = trainingRunFacade.findTrainingRunsByIds(ids);

    assertEquals(trainingRun1.getSandboxInstanceRefId(), result.get(0).getSandboxInstanceRefId());
    assertEquals(trainingRun2.getSandboxInstanceRefId(), result.get(1).getSandboxInstanceRefId());
  }

  @Test
  public void
      findTrainingRunsByIdsAsNonPrivilegedCallerMasksOtherParticipantsSandboxReferenceStably() {
    trainingRun1.setSandboxInstanceRefId("sandbox-own-instance");
    UserRef otherParticipant = new UserRef();
    otherParticipant.setId(2L);
    otherParticipant.setUserRefId(77L);
    trainingRun2.setParticipantRef(otherParticipant);
    trainingRun2.setSandboxInstanceRefId("sandbox-other-instance");
    List<Long> ids = List.of(trainingRun1.getId(), trainingRun2.getId());

    given(trainingRunService.findAllByIds(ids)).willReturn(List.of(trainingRun1, trainingRun2));
    given(securityService.hasRole(RoleTypeSecurity.ROLE_TRAINING_ADMINISTRATOR)).willReturn(false);
    given(securityService.isOrganizerOfGivenTrainingRuns(ids)).willReturn(false);
    given(securityService.getUserRefIdFromUserAndGroup()).willReturn(participant.getUserRefId());

    List<TrainingRunBasicDTO> firstResult = trainingRunFacade.findTrainingRunsByIds(ids);
    List<TrainingRunBasicDTO> secondResult = trainingRunFacade.findTrainingRunsByIds(ids);

    assertEquals(
        trainingRun1.getSandboxInstanceRefId(), firstResult.get(0).getSandboxInstanceRefId());
    assertNotEquals(
        trainingRun2.getSandboxInstanceRefId(), firstResult.get(1).getSandboxInstanceRefId());
    assertEquals(
        firstResult.get(1).getSandboxInstanceRefId(),
        secondResult.get(1).getSandboxInstanceRefId());
  }

  @Test
  public void findTrainingRunsByIdsWithAbsentSandboxReferenceKeepsItAbsentForNonPrivilegedCaller() {
    trainingRun1.setSandboxInstanceRefId(null);
    List<Long> ids = List.of(trainingRun1.getId());

    given(trainingRunService.findAllByIds(ids)).willReturn(List.of(trainingRun1));
    given(securityService.hasRole(RoleTypeSecurity.ROLE_TRAINING_ADMINISTRATOR)).willReturn(false);
    given(securityService.isOrganizerOfGivenTrainingRuns(ids)).willReturn(false);
    given(securityService.getUserRefIdFromUserAndGroup())
        .willReturn(participant.getUserRefId() + 1);

    List<TrainingRunBasicDTO> result = trainingRunFacade.findTrainingRunsByIds(ids);

    assertNull(result.get(0).getSandboxInstanceRefId());
  }
}
