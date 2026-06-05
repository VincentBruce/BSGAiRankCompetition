package com.bsgai.clickhouseops.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class TaskStateMachineContractTest {

    private static final LocalDateTime STARTED = LocalDateTime.of(2026, 6, 1, 10, 30);
    private static final LocalDateTime FINISHED = LocalDateTime.of(2026, 6, 1, 10, 31);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 1, 10, 32);

    private final TaskStateMachine stateMachine = new TaskStateMachine();

    @ParameterizedTest
    @MethodSource("runtimeTaskTransitions")
    void taskRuntimeTransitionMatrixIsExplicit(OperationTaskStatus from, OperationTaskStatus to, boolean allowed) {
        if (allowed) {
            stateMachine.validateTaskTransition(from, to, TaskTransitionSource.RUNTIME);
        } else {
            assertThatThrownBy(() -> stateMachine.validateTaskTransition(from, to, TaskTransitionSource.RUNTIME))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @ParameterizedTest
    @MethodSource("orphanTaskTransitions")
    void taskOrphanTransitionMatrixAllowsOnlyPendingToFailedExtraPath(
            OperationTaskStatus from,
            OperationTaskStatus to,
            boolean allowed) {
        if (allowed) {
            stateMachine.validateTaskTransition(from, to, TaskTransitionSource.ORPHAN_RECONCILIATION);
        } else {
            assertThatThrownBy(() -> stateMachine.validateTaskTransition(
                            from,
                            to,
                            TaskTransitionSource.ORPHAN_RECONCILIATION))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @ParameterizedTest
    @MethodSource("stepTransitions")
    void stepTransitionMatrixIsExplicit(OperationTaskStepStatus from, OperationTaskStepStatus to, boolean allowed) {
        if (allowed) {
            stateMachine.validateStepTransition(from, to);
        } else {
            assertThatThrownBy(() -> stateMachine.validateStepTransition(from, to))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @ParameterizedTest
    @MethodSource("taskTimestampCases")
    void taskTimestampRulesNeverClearExistingValues(
            OperationTaskStatus from,
            OperationTaskStatus to,
            LocalDateTime currentStartedAt,
            LocalDateTime currentFinishedAt,
            LocalDateTime expectedStartedAt,
            LocalDateTime expectedFinishedAt) {
        TaskTransitionEffect effect = stateMachine.taskTransitionEffect(
                from,
                to,
                TaskTransitionSource.RUNTIME,
                currentStartedAt,
                currentFinishedAt,
                NOW);

        assertThat(effect.startedAt()).isEqualTo(expectedStartedAt);
        assertThat(effect.finishedAt()).isEqualTo(expectedFinishedAt);
    }

    @ParameterizedTest
    @MethodSource("stepTimestampCases")
    void stepTimestampRulesMatchRuntimeContract(
            OperationTaskStepStatus from,
            OperationTaskStepStatus to,
            LocalDateTime currentStartedAt,
            LocalDateTime currentFinishedAt,
            LocalDateTime expectedStartedAt,
            LocalDateTime expectedFinishedAt) {
        TaskTransitionEffect effect = stateMachine.stepTransitionEffect(
                from,
                to,
                currentStartedAt,
                currentFinishedAt,
                NOW);

        assertThat(effect.startedAt()).isEqualTo(expectedStartedAt);
        assertThat(effect.finishedAt()).isEqualTo(expectedFinishedAt);
    }

    private static Stream<Arguments> runtimeTaskTransitions() {
        return taskPairs(TaskTransitionSource.RUNTIME);
    }

    private static Stream<Arguments> orphanTaskTransitions() {
        return taskPairs(TaskTransitionSource.ORPHAN_RECONCILIATION);
    }

    private static Stream<Arguments> taskPairs(TaskTransitionSource source) {
        return EnumSet.allOf(OperationTaskStatus.class).stream()
                .flatMap(from -> EnumSet.allOf(OperationTaskStatus.class).stream()
                        .map(to -> Arguments.of(from, to, isAllowedTaskTransition(from, to, source))));
    }

    private static boolean isAllowedTaskTransition(
            OperationTaskStatus from,
            OperationTaskStatus to,
            TaskTransitionSource source) {
        if (from == OperationTaskStatus.PENDING && to == OperationTaskStatus.RUNNING) {
            return true;
        }
        if (from == OperationTaskStatus.PENDING && to == OperationTaskStatus.TIMEOUT) {
            return true;
        }
        if (from == OperationTaskStatus.PENDING
                && to == OperationTaskStatus.FAILED
                && source == TaskTransitionSource.ORPHAN_RECONCILIATION) {
            return true;
        }
        return from == OperationTaskStatus.RUNNING
                && (to == OperationTaskStatus.SUCCEEDED
                        || to == OperationTaskStatus.FAILED
                        || to == OperationTaskStatus.TIMEOUT);
    }

    private static Stream<Arguments> stepTransitions() {
        return EnumSet.allOf(OperationTaskStepStatus.class).stream()
                .flatMap(from -> EnumSet.allOf(OperationTaskStepStatus.class).stream()
                        .map(to -> Arguments.of(from, to, isAllowedStepTransition(from, to))));
    }

    private static boolean isAllowedStepTransition(OperationTaskStepStatus from, OperationTaskStepStatus to) {
        if (from == OperationTaskStepStatus.PENDING) {
            return to == OperationTaskStepStatus.RUNNING
                    || to == OperationTaskStepStatus.SKIPPED
                    || to == OperationTaskStepStatus.TIMEOUT;
        }
        return from == OperationTaskStepStatus.RUNNING
                && (to == OperationTaskStepStatus.SUCCEEDED
                        || to == OperationTaskStepStatus.FAILED
                        || to == OperationTaskStepStatus.TIMEOUT);
    }

    private static Stream<Arguments> taskTimestampCases() {
        return Stream.of(
                Arguments.of(OperationTaskStatus.PENDING, OperationTaskStatus.RUNNING, null, null, NOW, null),
                Arguments.of(OperationTaskStatus.PENDING, OperationTaskStatus.RUNNING, STARTED, null, STARTED, null),
                Arguments.of(OperationTaskStatus.RUNNING, OperationTaskStatus.FAILED, STARTED, null, STARTED, NOW),
                Arguments.of(OperationTaskStatus.RUNNING, OperationTaskStatus.TIMEOUT, STARTED, FINISHED, STARTED, FINISHED),
                Arguments.of(OperationTaskStatus.RUNNING, OperationTaskStatus.SUCCEEDED, null, null, null, NOW));
    }

    private static Stream<Arguments> stepTimestampCases() {
        return Stream.of(
                Arguments.of(OperationTaskStepStatus.PENDING, OperationTaskStepStatus.RUNNING, null, null, NOW, null),
                Arguments.of(OperationTaskStepStatus.PENDING, OperationTaskStepStatus.SKIPPED, null, null, null, NOW),
                Arguments.of(OperationTaskStepStatus.RUNNING, OperationTaskStepStatus.FAILED, STARTED, null, STARTED, NOW),
                Arguments.of(OperationTaskStepStatus.RUNNING, OperationTaskStepStatus.TIMEOUT, STARTED, FINISHED, STARTED, FINISHED));
    }
}
