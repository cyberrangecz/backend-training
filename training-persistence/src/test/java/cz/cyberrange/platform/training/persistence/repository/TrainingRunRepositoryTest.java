package cz.cyberrange.platform.training.persistence.repository;

import static org.junit.jupiter.api.Assertions.*;

import com.querydsl.core.types.Predicate;
import com.querydsl.core.types.dsl.PathBuilder;
import cz.cyberrange.platform.training.persistence.model.InfoLevel;
import cz.cyberrange.platform.training.persistence.model.TrainingDefinition;
import cz.cyberrange.platform.training.persistence.model.TrainingInstance;
import cz.cyberrange.platform.training.persistence.model.TrainingRun;
import cz.cyberrange.platform.training.persistence.model.UserRef;
import cz.cyberrange.platform.training.persistence.util.TestDataFactory;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

@DataJpaTest
public class TrainingRunRepositoryTest {

  @Autowired private TestEntityManager entityManager;
  @Autowired private TestDataFactory testDataFactory;
  @Autowired private TrainingRunRepository trainingRunRepository;

  private TrainingRun trainingRun1, trainingRun2, secondFinishedRun;
  private TrainingInstance trainingInstance;
  private TrainingDefinition trainingDefinition;
  private InfoLevel infoLevel;
  private UserRef participantRef;
  private Pageable pageable;
  private Predicate predicate;

  @BeforeEach
  public void init() {
    trainingDefinition = testDataFactory.getArchivedDefinition();

    infoLevel = testDataFactory.getInfoLevel1();

    participantRef = new UserRef();
    participantRef.setUserRefId(1L);

    trainingInstance = testDataFactory.getOngoingInstance();
    trainingInstance.setTrainingDefinition(entityManager.persist(trainingDefinition));

    trainingRun2 = testDataFactory.getRunningRun();
    trainingRun2.setCurrentLevel(entityManager.persist(infoLevel));
    trainingRun2.setParticipantRef(entityManager.persist(participantRef));
    trainingRun2.setTrainingInstance(entityManager.persist(trainingInstance));
    trainingRun2.setSandboxInstanceRefId("1L");
    trainingRun2.setSandboxInstanceAllocationId(1);

    trainingRun1 = testDataFactory.getFinishedRun();
    trainingRun1.setCurrentLevel(entityManager.persist(infoLevel));
    trainingRun1.setParticipantRef(entityManager.persist(participantRef));
    trainingRun1.setTrainingInstance(entityManager.persist(trainingInstance));
    trainingRun1.setSandboxInstanceRefId("2L");
    trainingRun1.setSandboxInstanceAllocationId(2);

    secondFinishedRun = testDataFactory.getSecondFinishedRun();
    secondFinishedRun.setCurrentLevel(entityManager.persist(infoLevel));
    secondFinishedRun.setParticipantRef(entityManager.persist(participantRef));
    secondFinishedRun.setTrainingInstance(entityManager.persist(trainingInstance));
    secondFinishedRun.setSandboxInstanceRefId("3L");
    secondFinishedRun.setSandboxInstanceAllocationId(3);

    pageable = PageRequest.of(0, 4);
  }

  @Test
  public void findByIdWithLevel() {
    Long trainingRunId = (Long) entityManager.persistAndGetId(trainingRun2);
    Optional<TrainingRun> optionalTrainingRun =
        trainingRunRepository.findByIdWithLevel(trainingRunId);
    assertTrue(optionalTrainingRun.isPresent());
    assertTrue(optionalTrainingRun.get().getCurrentLevel() instanceof InfoLevel);
  }

  @Test
  public void findUnfinishedTrainingRunOfUserWithoutSandbox() {
    trainingRun2.setSandboxInstanceRefId(null);
    entityManager.persist(trainingRun1);
    entityManager.persist(trainingRun2);
    entityManager.persist(secondFinishedRun);

    Optional<TrainingRun> run =
        trainingRunRepository.findUnfinishedTrainingRunOfUser(
            trainingInstance.getAccessToken(), participantRef.getUserRefId());

    assertTrue(run.isPresent());
    assertEquals(trainingRun2, run.get());
  }

  @Test
  public void findCompletedTrainingRunsOfUserReturnsFinishedRunsNewestFirst() {
    entityManager.persist(trainingRun1);
    entityManager.persist(trainingRun2);
    entityManager.persist(secondFinishedRun);

    List<TrainingRun> runs =
        trainingRunRepository.findCompletedTrainingRunsOfUser(
            trainingInstance.getAccessToken(), participantRef.getUserRefId());

    assertEquals(List.of(secondFinishedRun, trainingRun1), runs);
  }

  @Test
  public void findCompletedTrainingRunsOfUserLeavesOutOtherUsersAndOtherInstances() {
    UserRef otherParticipantRef = new UserRef();
    otherParticipantRef.setUserRefId(2L);
    TrainingRun otherUsersRun = testDataFactory.getSecondFinishedRun();
    otherUsersRun.setCurrentLevel(infoLevel);
    otherUsersRun.setParticipantRef(entityManager.persist(otherParticipantRef));
    otherUsersRun.setTrainingInstance(trainingInstance);
    otherUsersRun.setSandboxInstanceRefId("4L");
    otherUsersRun.setSandboxInstanceAllocationId(4);

    TrainingInstance otherInstance = testDataFactory.getOngoingInstance();
    otherInstance.setAccessToken("other-token-1234");
    otherInstance.setTrainingDefinition(trainingDefinition);
    TrainingRun otherInstancesRun = testDataFactory.getSecondFinishedRun();
    otherInstancesRun.setCurrentLevel(infoLevel);
    otherInstancesRun.setParticipantRef(participantRef);
    otherInstancesRun.setTrainingInstance(entityManager.persist(otherInstance));
    otherInstancesRun.setSandboxInstanceRefId("5L");
    otherInstancesRun.setSandboxInstanceAllocationId(5);

    entityManager.persist(trainingRun1);
    entityManager.persist(trainingRun2);
    entityManager.persist(otherUsersRun);
    entityManager.persist(otherInstancesRun);

    assertEquals(
        List.of(trainingRun1),
        trainingRunRepository.findCompletedTrainingRunsOfUser(
            trainingInstance.getAccessToken(), participantRef.getUserRefId()));
    assertEquals(
        List.of(otherUsersRun),
        trainingRunRepository.findCompletedTrainingRunsOfUser(
            trainingInstance.getAccessToken(), otherParticipantRef.getUserRefId()));
  }

  @Test
  public void findAllBySandboxInstanceAllocationIds() {
    entityManager.persist(trainingRun1);
    entityManager.persist(trainingRun2);
    entityManager.persist(secondFinishedRun);

    List<TrainingRun> trainingRuns =
        trainingRunRepository.findAllBySandboxInstanceAllocationIds(List.of(1, 3, 99));

    assertEquals(2, trainingRuns.size());
    assertTrue(trainingRuns.contains(trainingRun2));
    assertTrue(trainingRuns.contains(secondFinishedRun));
  }

  @Test
  public void existsBySandboxInstanceAllocationIdAndIdNot() {
    secondFinishedRun.setSandboxInstanceAllocationId(1);
    entityManager.persist(trainingRun2);
    entityManager.persist(secondFinishedRun);

    assertTrue(
        trainingRunRepository.existsBySandboxInstanceAllocationIdAndIdNot(1, trainingRun2.getId()));
    assertFalse(
        trainingRunRepository.existsBySandboxInstanceAllocationIdAndIdNot(2, trainingRun2.getId()));
  }

  @Test
  public void existsBySandboxInstanceAllocationIdAndIdNotLeavesOutTheGivenRun() {
    entityManager.persist(trainingRun2);

    assertFalse(
        trainingRunRepository.existsBySandboxInstanceAllocationIdAndIdNot(1, trainingRun2.getId()));
  }

  @Test
  public void existsBySandboxInstanceRefIdOrPreviousSandboxInstanceRefId() {
    secondFinishedRun.setPreviousSandboxInstanceRefId("previous-sandbox");
    entityManager.persist(trainingRun2);
    entityManager.persist(secondFinishedRun);

    assertTrue(
        trainingRunRepository.existsBySandboxInstanceRefIdOrPreviousSandboxInstanceRefId(
            "1L", "1L"));
    assertTrue(
        trainingRunRepository.existsBySandboxInstanceRefIdOrPreviousSandboxInstanceRefId(
            "previous-sandbox", "previous-sandbox"));
    assertFalse(
        trainingRunRepository.existsBySandboxInstanceRefIdOrPreviousSandboxInstanceRefId(
            "unused-sandbox", "unused-sandbox"));
  }

  @Test
  public void findById() throws Exception {
    long expectedId = entityManager.persist(trainingRun1).getId();
    Optional<TrainingRun> optionalTR = trainingRunRepository.findById(expectedId);
    TrainingRun tr = optionalTR.orElseThrow(() -> new Exception("Training run should be found"));
    assertEquals(trainingRun1, tr);
  }

  @Test
  public void findAll() {
    List<TrainingRun> expectedTrainingRuns = Arrays.asList(trainingRun1, trainingRun2);
    expectedTrainingRuns.forEach(t -> entityManager.persist(t));
    List<TrainingRun> resultTrainingRuns = trainingRunRepository.findAll();
    assertNotNull(resultTrainingRuns);
    assertTrue(resultTrainingRuns.containsAll(expectedTrainingRuns));
    assertEquals(expectedTrainingRuns.size(), resultTrainingRuns.size());
  }

  @Test
  public void findAllByParticipantRefLogin() {
    entityManager.persist(trainingRun1);
    entityManager.persist(trainingRun2);
    PathBuilder<TrainingRun> tR = new PathBuilder<>(TrainingRun.class, "trainingRun");
    predicate = tR.isNotNull();
    List<TrainingRun> trainingRuns =
        trainingRunRepository.findAllByParticipantRefId(1L, predicate, pageable).getContent();
    assertTrue(trainingRuns.contains(trainingRun1));
    assertTrue(trainingRuns.contains(trainingRun2));
    assertEquals(2, trainingRuns.size());
  }

  @Test
  public void findAllByTrainingDefinitionIdAndParticipantRefId() {
    entityManager.persistAndFlush(trainingRun1);
    List<TrainingRun> trainingRuns =
        trainingRunRepository
            .findAllByTrainingDefinitionIdAndParticipantUserRefId(
                trainingDefinition.getId(), participantRef.getUserRefId(), pageable)
            .getContent();
    assertEquals(1, trainingRuns.size());
  }

  @Test
  public void findAllByTrainingInstanceId() {
    entityManager.persist(trainingRun1);
    entityManager.persist(trainingRun2);
    List<TrainingRun> trainingRuns =
        trainingRunRepository
            .findAllByTrainingInstanceId(trainingInstance.getId(), pageable)
            .getContent();
    assertEquals(2, trainingRuns.size());
    assertTrue(trainingRuns.contains(trainingRun1));
    assertTrue(trainingRuns.contains(trainingRun2));
  }

  @Test
  public void findAllByTrainingDefinitionId() {
    entityManager.persist(trainingRun1);
    entityManager.persist(trainingRun2);
    List<TrainingRun> trainingRuns =
        trainingRunRepository
            .findAllByTrainingDefinitionId(trainingDefinition.getId(), pageable)
            .getContent();
    assertEquals(2, trainingRuns.size());
    assertTrue(trainingRuns.contains(trainingRun1));
    assertTrue(trainingRuns.contains(trainingRun2));
  }

  @Test
  public void deleteTrainingRunsByTrainingInstance() {
    entityManager.persist(trainingRun1);
    entityManager.persist(trainingRun2);
    trainingRunRepository.deleteTrainingRunsByTrainingInstance(trainingInstance.getId());
    Page<TrainingRun> trainingRunsAfterDelete =
        trainingRunRepository.findAllByTrainingInstanceId(trainingInstance.getId(), pageable);
    assertEquals(0, trainingRunsAfterDelete.getContent().size());
    assertFalse(trainingRunsAfterDelete.getContent().contains(trainingRun1));
    assertFalse(trainingRunsAfterDelete.getContent().contains(trainingRun2));
  }

  @Test
  public void findAllByTrainingDefinitionIdPaginationTest() {
    entityManager.persist(trainingRun1);
    entityManager.persist(trainingRun2);
    pageable = PageRequest.of(0, 1);
    Page<TrainingRun> trainingRuns =
        trainingRunRepository.findAllByTrainingDefinitionId(trainingDefinition.getId(), pageable);
    assertEquals(1, trainingRuns.getContent().size());

    pageable = PageRequest.of(1, 1);
    trainingRuns =
        trainingRunRepository.findAllByTrainingDefinitionId(trainingDefinition.getId(), pageable);
    assertEquals(1, trainingRuns.getContent().size());
  }

  @Test
  public void findAllByTrainingDefinitionIdAndUserRefIdPaginationTest() {
    entityManager.persist(trainingRun1);
    entityManager.persist(trainingRun2);
    pageable = PageRequest.of(0, 1);
    Page<TrainingRun> trainingRuns =
        trainingRunRepository.findAllByTrainingDefinitionIdAndParticipantUserRefId(
            trainingDefinition.getId(), participantRef.getUserRefId(), pageable);
    assertEquals(1, trainingRuns.getContent().size());

    pageable = PageRequest.of(1, 1);
    trainingRuns =
        trainingRunRepository.findAllByTrainingDefinitionIdAndParticipantUserRefId(
            trainingDefinition.getId(), participantRef.getUserRefId(), pageable);
    assertEquals(1, trainingRuns.getContent().size());
  }

  @Test
  public void findAllByParticipantRefIdPaginationTest() {
    entityManager.persist(trainingRun1);
    entityManager.persist(trainingRun2);
    pageable = PageRequest.of(0, 1);
    PathBuilder<TrainingRun> tR = new PathBuilder<>(TrainingRun.class, "trainingRun");
    predicate = tR.isNotNull();

    Page<TrainingRun> trainingRuns =
        trainingRunRepository.findAllByParticipantRefId(
            participantRef.getUserRefId(), predicate, pageable);
    assertEquals(1, trainingRuns.getContent().size());

    pageable = PageRequest.of(1, 1);
    trainingRuns =
        trainingRunRepository.findAllByParticipantRefId(
            participantRef.getUserRefId(), predicate, pageable);
    assertEquals(1, trainingRuns.getContent().size());
  }

  @Test
  public void findAllByTrainingInstanceIdPaginationTest() {
    entityManager.persist(trainingRun1);
    entityManager.persist(trainingRun2);
    pageable = PageRequest.of(0, 1);
    Page<TrainingRun> trainingRuns =
        trainingRunRepository.findAllByTrainingInstanceId(trainingInstance.getId(), pageable);
    assertEquals(1, trainingRuns.getContent().size());

    pageable = PageRequest.of(1, 1);
    trainingRuns =
        trainingRunRepository.findAllByTrainingInstanceId(trainingInstance.getId(), pageable);
    assertEquals(1, trainingRuns.getContent().size());
  }
}
