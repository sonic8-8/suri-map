package com.surimap.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ExceptionStructureTest {

    private static final Path MAIN_SOURCE_ROOT = Path.of("src/main/java");
    private static final Pattern CLASS_WITH_PARENT =
            Pattern.compile("\\bclass\\s+(\\w+)(?:<[^>]*>)?\\s+extends\\s+([\\w.]+)");
    private static final Pattern THROWABLE_TYPE_NAME =
            Pattern.compile("(Exception|Throwable|Error)$");

    private static final Set<String> EXCEPTION_CLASSES_WITH_RECOVERY_OR_SYSTEM_REASON =
            Set.of(
                    "BusinessException",
                    "IncidentImportDependencyException",
                    "ServerSentEventRefetchRequiredException",
                    "OwnerInvocationFailure",
                    "TileUnavailableException");

    private static final Set<String> LEGACY_EXCEPTION_CLASSES_PENDING_MIGRATION =
            Set.of(
                    "AreaStateConflictException",
                    "ChannelNotAllowedException",
                    "DeviceRequiredException",
                    "GuardException",
                    "HandoverApiException",
                    "IdempotencyMismatchException",
                    "IncidentAccessDeniedException",
                    "IncidentApiException",
                    "IncidentLifecycleGuardException",
                    "InvalidEventPublishRequestException",
                    "InvalidGeometryException",
                    "InvalidGpsPathBatchException",
                    "OfflinePackageApiException",
                    "OpComparisonApiException",
                    "OpMismatchException",
                    "OpRequiredException",
                    "OperationalPeriodApiException",
                    "OutboxRequeueApiException",
                    "OverallSearchAreaRequiredException",
                    "PolicePhoneRequiredException",
                    "RoleDeniedException",
                    "SearchAreaApiException",
                    "SearchAreaBoundaryAlertException",
                    "SearchPathApiException",
                    "SearchPathGuardException",
                    "SyncClockApiException",
                    "TeamNotAssignedException",
                    "TileChannelNotAllowedException",
                    "WriteConflictException");

    private static final Set<String> LEGACY_EXCEPTION_HANDLER_CLASSES_PENDING_MIGRATION =
            Set.of(
                    "GuardExceptionHandler",
                    "HandoverApiExceptionHandler",
                    "IdempotencyExceptionHandler",
                    "IncidentExceptionHandler",
                    "OpComparisonExceptionHandler",
                    "OperationalPeriodExceptionHandler",
                    "OutboxRequeueExceptionHandler",
                    "PathExceptionHandler",
                    "SearchAreaBoundaryAlertExceptionHandler",
                    "SearchAreaExceptionHandler",
                    "SearchPathExceptionHandler",
                    "SearchPathQueryExceptionHandler",
                    "SyncClockExceptionHandler",
                    "TileExceptionHandler");

    @Test
    @DisplayName("main 코드에는 허용 목록에 없는 예외 class가 없다")
    void mainSource_definesNoExceptionClassOutsideAllowedSet() {
        Set<String> unexpectedExceptionClasses = new TreeSet<>(exceptionClassNames());
        unexpectedExceptionClasses.removeAll(EXCEPTION_CLASSES_WITH_RECOVERY_OR_SYSTEM_REASON);
        unexpectedExceptionClasses.removeAll(LEGACY_EXCEPTION_CLASSES_PENDING_MIGRATION);

        assertThat(unexpectedExceptionClasses)
                .as(
                        "비즈니스 규칙 위반은 BusinessException과 ErrorCode로 던진다(backend/AGENTS.md 예외 처리 기준). "
                                + "catch로 따로 잡아 복구할 이유가 있거나 시스템 장애를 나타낼 때만 허용 목록에 더하고 그 이유를 PR에 쓴다.")
                .isEmpty();
    }

    @Test
    @DisplayName("main 코드에는 허용 목록에 없는 @ExceptionHandler class가 없다")
    void mainSource_definesNoExceptionHandlerClassOutsideAllowedSet() {
        Set<String> unexpectedHandlers = new TreeSet<>(exceptionHandlerClassNames());
        unexpectedHandlers.remove("GlobalExceptionHandler");
        unexpectedHandlers.removeAll(LEGACY_EXCEPTION_HANDLER_CLASSES_PENDING_MIGRATION);

        assertThat(unexpectedHandlers)
                .as(
                        "BusinessException 응답은 GlobalExceptionHandler에서 만든다(backend/AGENTS.md 예외 처리 기준). "
                                + "Controller나 도메인 class에 @ExceptionHandler를 새로 두지 않는다.")
                .isEmpty();
    }

    private static Set<String> exceptionClassNames() {
        Map<String, String> parentByClassName = new HashMap<>();
        forEachMainSourceFile(
                (file, source) -> {
                    Matcher matcher = CLASS_WITH_PARENT.matcher(source);
                    while (matcher.find()) {
                        String parent = matcher.group(2);
                        parentByClassName.put(
                                matcher.group(1), parent.substring(parent.lastIndexOf('.') + 1));
                    }
                });

        Set<String> exceptionClassNames = new TreeSet<>();
        boolean foundNewExceptionClass = true;
        while (foundNewExceptionClass) {
            foundNewExceptionClass = false;
            for (Map.Entry<String, String> classAndParent : parentByClassName.entrySet()) {
                String parent = classAndParent.getValue();
                boolean extendsThrowable =
                        exceptionClassNames.contains(parent)
                                || THROWABLE_TYPE_NAME.matcher(parent).find();
                if (extendsThrowable && exceptionClassNames.add(classAndParent.getKey())) {
                    foundNewExceptionClass = true;
                }
            }
        }
        return exceptionClassNames;
    }

    private static Set<String> exceptionHandlerClassNames() {
        Set<String> handlerClassNames = new TreeSet<>();
        forEachMainSourceFile(
                (file, source) -> {
                    if (source.contains("@ExceptionHandler")) {
                        String fileName = file.getFileName().toString();
                        handlerClassNames.add(
                                fileName.substring(0, fileName.length() - ".java".length()));
                    }
                });
        return handlerClassNames;
    }

    private static void forEachMainSourceFile(BiConsumer<Path, String> fileAndSourceConsumer) {
        try (Stream<Path> files = Files.walk(MAIN_SOURCE_ROOT)) {
            files.filter(file -> file.toString().endsWith(".java"))
                    .forEach(file -> fileAndSourceConsumer.accept(file, readSource(file)));
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static String readSource(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
