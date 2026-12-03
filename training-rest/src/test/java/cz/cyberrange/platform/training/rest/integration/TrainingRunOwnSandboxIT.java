package cz.cyberrange.platform.training.rest.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.tomakehurst.wiremock.client.WireMock;
import cz.cyberrange.platform.training.api.responses.AllocationUnitInfo;
import cz.cyberrange.platform.training.api.responses.SandboxRequestInfo;
import cz.cyberrange.platform.training.persistence.model.InfoLevel;
import cz.cyberrange.platform.training.persistence.model.TrainingDefinition;
import cz.cyberrange.platform.training.persistence.model.TrainingInstance;
import cz.cyberrange.platform.training.persistence.model.TrainingLevel;
import cz.cyberrange.platform.training.persistence.model.TrainingRun;
import cz.cyberrange.platform.training.persistence.model.UserRef;
import cz.cyberrange.platform.training.persistence.model.enums.TRState;
import cz.cyberrange.platform.training.service.enums.RoleTypeSecurity;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Exercises the token entry of an instance whose trainees allocate their own sandboxes: what the
 * response says about the sandbox, which sandbox service calls the entry makes, and what it leaves
 * in the database. The sandbox service is answered by the stub server.
 */
class TrainingRunOwnSandboxIT extends AbstractIntegrationTest {

  private static final long TRAINEE_USER_REF_ID = 5101L;
  private static final long ORGANIZER_USER_REF_ID = 5103L;
  private static final long DESIGNER_USER_REF_ID = 5105L;
  private static final long POOL_ID = 11L;
  private static final long OTHER_POOL_ID = 12L;
  private static final String SANDBOX = IntegrationTestInfrastructure.SANDBOX_SERVICE_PATH;
  private static final String UNITS_PATH = SANDBOX + "/sandbox-allocation-units/";
  private static final String BY_CREATOR_PATH = UNITS_PATH + "by-creator";
  private static final String ALLOCATION_PATH =
      SANDBOX + "/pools/" + POOL_ID + "/sandbox-allocation-units";
  private static final String ACCESS_TOKEN = "own-1234";
  private static final String SANDBOX_ID = "11111111-1111-4111-8111-111111111111";
  private static final String NEW_SANDBOX_ID = "33333333-3333-4333-8333-333333333333";
  private static final RoleTypeSecurity TRAINEE = RoleTypeSecurity.ROLE_TRAINING_TRAINEE;
  private static final int FINISHED_UNIT_ID = 7;
  private static final int NEW_UNIT_ID = 9;

  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private EntityManager entityManager;

  private final JsonMapper jsonMapper = new JsonMapper();

  private TrainingRunScenarioSeeder seeder;
  private UserRef trainee;
  private UserRef organizer;
  private TrainingDefinition definition;
  private InfoLevel infoLevel;
  private TrainingLevel trainingLevel;
  private TrainingInstance instance;

  @BeforeEach
  void seedScenario() {
    seeder = new TrainingRunScenarioSeeder(transactionTemplate, entityManager, jdbcTemplate);
    seeder.deleteAll();
    trainee = seeder.userRef(TRAINEE_USER_REF_ID);
    organizer = seeder.userRef(ORGANIZER_USER_REF_ID);
    UserRef designer = seeder.userRef(DESIGNER_USER_REF_ID);
    definition = seeder.definition("own sandbox definition", designer);
    infoLevel = seeder.infoLevel(definition, 0);
    trainingLevel = seeder.trainingLevel(definition, 1, true);
    instance = ownSandboxInstance(ACCESS_TOKEN, minutesFromNow(-60), minutesFromNow(60));
  }

  @AfterEach
  void deleteScenario() {
    seeder.deleteAll();
  }

  @Test
  @DisplayName("Entering with the token of a finished run names the run and allocates nothing")
  void accessTrainingRun_finishedRunWithoutAllocation_returnsCompletedRunAndCallsNoAllocation()
      throws Exception {
    TrainingRun finishedRun = finishedRun(null);

    enter()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.run_completed").value(true))
        .andExpect(jsonPath("$.training_run_id").value(finishedRun.getId()))
        .andExpect(jsonPath("$.sandbox_state").doesNotExist());

    externalServices.verify(0, getRequestedFor(urlPathEqualTo(BY_CREATOR_PATH)));
    externalServices.verify(0, postRequestedFor(urlPathEqualTo(ALLOCATION_PATH)));
    assertThat(count("training_run", "training_instance_id = ?", instance.getId())).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "Entering with the token of a finished run asks again for the removal of its sandbox")
  void accessTrainingRun_finishedRunWithLockedSandbox_retriesRemovalAndReturnsCompletedRun()
      throws Exception {
    finishedRun(FINISHED_UNIT_ID);
    stubCleanup(FINISHED_UNIT_ID, 201);

    enter().andExpect(status().isOk()).andExpect(jsonPath("$.run_completed").value(true));

    externalServices.verify(
        1, postRequestedFor(urlPathEqualTo(UNITS_PATH + FINISHED_UNIT_ID + "/cleanup-request")));
    externalServices.verify(0, postRequestedFor(urlPathEqualTo(ALLOCATION_PATH)));
  }

  @Test
  @DisplayName("Entering with the token of a finished run still answers when the removal fails")
  void accessTrainingRun_finishedRunWhoseRemovalFails_stillReturnsCompletedRun() throws Exception {
    finishedRun(FINISHED_UNIT_ID);
    stubCleanup(FINISHED_UNIT_ID, 500);

    enter().andExpect(status().isOk()).andExpect(jsonPath("$.run_completed").value(true));
  }

  @Test
  @DisplayName(
      "Entering shortly after the instance ended still shows the results of a finished run")
  void accessTrainingRun_finishedRunInGracePeriod_returnsCompletedRun() throws Exception {
    TrainingInstance endedInstance =
        ownSandboxInstance("ended-own", minutesFromNow(-120), minutesFromNow(-1));
    TrainingRun finishedRun =
        seeder.run(endedInstance, trainee, infoLevel, TRState.FINISHED, SANDBOX_ID, true);

    enter("ended-own")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.run_completed").value(true))
        .andExpect(jsonPath("$.training_run_id").value(finishedRun.getId()));
  }

  @Test
  @DisplayName("Entering shortly after the instance ended without a run starts nothing")
  void accessTrainingRun_noRunInGracePeriod_returnsConflictWithoutSandboxCalls() throws Exception {
    ownSandboxInstance("ended-own", minutesFromNow(-120), minutesFromNow(-1));

    enter("ended-own")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.entity_error_detail.entity").value("TrainingInstance"))
        .andExpect(
            jsonPath("$.entity_error_detail.reason")
                .value(org.hamcrest.Matchers.startsWith("The training instance ended at ")));

    externalServices.verify(0, postRequestedFor(urlPathEqualTo(ALLOCATION_PATH)));
    assertThat(count("training_run", "user_ref_id = ?", trainee.getId())).isZero();
  }

  @Test
  @DisplayName("Entering while another sandbox of the caller is active names it and starts no run")
  void accessTrainingRun_activeSandboxInOtherPool_returnsBlockedWithBlockingSandbox()
      throws Exception {
    stubOwnUnits(unit(5, OTHER_POOL_ID, null, List.of("FINISHED", "RUNNING", "IN_QUEUE")));

    enter()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sandbox_state").value("BLOCKED"))
        .andExpect(jsonPath("$.allow_allocate").value(false))
        .andExpect(jsonPath("$.blocking_sandbox.id").value(5))
        .andExpect(jsonPath("$.blocking_sandbox.building").value(true))
        .andExpect(jsonPath("$.abstract_level_dto").doesNotExist());

    assertThat(count("training_run", "user_ref_id = ?", trainee.getId())).isZero();
    externalServices.verify(0, postRequestedFor(urlPathEqualTo(ALLOCATION_PATH)));
  }

  @Test
  @DisplayName("Entering without a run allocates a sandbox and keeps the caller on the overview")
  void accessTrainingRun_noRunAndNoSandbox_allocatesSandboxAndReportsPreparing() throws Exception {
    stubOwnUnits();
    stubAllocation(unit(NEW_UNIT_ID, POOL_ID, null, List.of("RUNNING", "IN_QUEUE", "IN_QUEUE")));

    enter()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sandbox_state").value("PREPARING"))
        .andExpect(jsonPath("$.training_run_id").isNumber())
        .andExpect(jsonPath("$.abstract_level_dto").doesNotExist());

    assertThat(count("training_run", "training_instance_id = ?", instance.getId())).isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT sandbox_instance_allocation_id FROM training_run", Integer.class))
        .isEqualTo(NEW_UNIT_ID);
    externalServices.verify(1, postRequestedFor(urlPathEqualTo(ALLOCATION_PATH)));
  }

  @Test
  @DisplayName("Entering when the pool is full is forbidden with the shared text and leaves no run")
  void accessTrainingRun_poolFull_returnsForbiddenWithoutRunOrLock() throws Exception {
    stubOwnUnits();
    externalServices.stubFor(
        WireMock.post(urlPathEqualTo(ALLOCATION_PATH))
            .willReturn(
                aResponse()
                    .withStatus(400)
                    .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .withBody(
                        "{\"detail\":\"Current pool size is 3/3, cannot build 1 more sandboxes\"}")));

    enter()
        .andExpect(status().isForbidden())
        .andExpect(
            jsonPath("$.message")
                .value(org.hamcrest.Matchers.containsString("There is no available sandbox")))
        .andExpect(
            jsonPath("$.message")
                .value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("11"))));

    assertThat(count("training_run", "user_ref_id = ?", trainee.getId())).isZero();
    assertThat(
            count("training_run_acquisition_lock", "participant_ref_id = ?", TRAINEE_USER_REF_ID))
        .isZero();
  }

  @Test
  @DisplayName("Entering a running run whose sandbox is ready returns its level and ready state")
  void accessTrainingRun_runWithReadySandbox_entersLevel() throws Exception {
    TrainingRun run = runningRun(FINISHED_UNIT_ID, SANDBOX_ID);
    stubUnit(
        unit(FINISHED_UNIT_ID, POOL_ID, SANDBOX_ID, List.of("FINISHED", "FINISHED", "FINISHED")));

    enter()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.training_run_id").value(run.getId()))
        .andExpect(jsonPath("$.sandbox_state").value("READY"))
        .andExpect(jsonPath("$.sandbox_instance_ref_id").value(SANDBOX_ID))
        .andExpect(jsonPath("$.abstract_level_dto.id").value(trainingLevel.getId()));
  }

  @Test
  @DisplayName("Entering a running run whose sandbox is gone allocates a replacement and says so")
  void accessTrainingRun_runWhoseSandboxIsGone_reportsReplacedSandbox() throws Exception {
    TrainingRun run = runningRun(FINISHED_UNIT_ID, SANDBOX_ID);
    externalServices.stubFor(
        WireMock.get(urlPathEqualTo(UNITS_PATH + FINISHED_UNIT_ID))
            .willReturn(aResponse().withStatus(404)));
    stubOwnUnits();
    stubAllocation(unit(NEW_UNIT_ID, POOL_ID, null, List.of("RUNNING", "IN_QUEUE", "IN_QUEUE")));

    enter()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.training_run_id").value(run.getId()))
        .andExpect(jsonPath("$.sandbox_state").value("REPLACED"))
        .andExpect(jsonPath("$.abstract_level_dto").doesNotExist())
        .andExpect(jsonPath("$.active_sandboxes", hasSize(0)));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT sandbox_instance_allocation_id FROM training_run WHERE id = ?",
                Integer.class,
                run.getId()))
        .isEqualTo(NEW_UNIT_ID);
  }

  private ResultActions enter() throws Exception {
    return enter(ACCESS_TOKEN);
  }

  private ResultActions enter(String accessToken) throws Exception {
    stubLoggedInUser(TRAINEE_USER_REF_ID);
    return mockMvc.perform(
        post("/training-runs").param("accessToken", accessToken).with(callerWithRoles(TRAINEE)));
  }

  private TrainingInstance ownSandboxInstance(
      String accessToken, java.time.LocalDateTime start, java.time.LocalDateTime end) {
    TrainingInstance created =
        seeder.instance(definition, accessToken, POOL_ID, false, start, end, organizer);
    jdbcTemplate.update(
        "UPDATE training_instance SET managed = FALSE WHERE id = ?", created.getId());
    return created;
  }

  private static java.time.LocalDateTime minutesFromNow(int minutes) {
    return TrainingRunScenarioSeeder.now().plusMinutes(minutes);
  }

  private TrainingRun finishedRun(Integer allocationUnitId) {
    TrainingRun run = seeder.run(instance, trainee, infoLevel, TRState.FINISHED, SANDBOX_ID, true);
    if (allocationUnitId != null) {
      seeder.updateRun(run.getId(), "sandbox_instance_allocation_id = " + allocationUnitId);
    }
    return run;
  }

  private TrainingRun runningRun(int allocationUnitId, String sandboxId) {
    TrainingRun run =
        seeder.run(instance, trainee, trainingLevel, TRState.RUNNING, sandboxId, false);
    seeder.updateRun(run.getId(), "sandbox_instance_allocation_id = " + allocationUnitId);
    return run;
  }

  private long count(String table, String where, Object... arguments) {
    return jdbcTemplate.queryForObject(
        "SELECT COUNT(*) FROM " + table + " WHERE " + where, Long.class, arguments);
  }

  private void stubCleanup(int unitId, int responseStatus) {
    externalServices.stubFor(
        WireMock.post(urlPathEqualTo(UNITS_PATH + unitId + "/cleanup-request"))
            .willReturn(aResponse().withStatus(responseStatus)));
  }

  private void stubOwnUnits(AllocationUnitInfo... units) throws Exception {
    externalServices.stubFor(
        WireMock.get(urlPathEqualTo(BY_CREATOR_PATH))
            .willReturn(okJson(jsonMapper.writeValueAsString(List.of(units)))));
  }

  private void stubUnit(AllocationUnitInfo unit) throws Exception {
    externalServices.stubFor(
        WireMock.get(urlPathEqualTo(UNITS_PATH + unit.getId()))
            .willReturn(okJson(jsonMapper.writeValueAsString(unit))));
  }

  private void stubAllocation(AllocationUnitInfo unit) throws Exception {
    externalServices.stubFor(
        WireMock.post(urlPathEqualTo(ALLOCATION_PATH))
            .willReturn(okJson(jsonMapper.writeValueAsString(List.of(unit)))));
    stubUnit(unit);
  }

  private static AllocationUnitInfo unit(
      int id, long poolId, String sandboxId, List<String> stages) {
    SandboxRequestInfo allocationRequest = new SandboxRequestInfo();
    allocationRequest.setId(id);
    allocationRequest.setAllocationUnitId(id);
    allocationRequest.setStages(stages);
    AllocationUnitInfo unit = new AllocationUnitInfo();
    unit.setId(id);
    unit.setPoolId(poolId);
    unit.setSandboxId(sandboxId);
    unit.setAllocationRequest(allocationRequest);
    return unit;
  }
}
