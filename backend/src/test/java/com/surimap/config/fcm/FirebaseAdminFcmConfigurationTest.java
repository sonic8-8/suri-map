package com.surimap.config.fcm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.surimap.client.fcm.FcmDispatcherPort;
import com.surimap.client.fcm.FirebaseFcmDispatcher;
import com.surimap.client.fcm.FirebaseFcmSender;
import com.surimap.policephone.PolicePhonePersistenceService;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class FirebaseAdminFcmConfigurationTest {

    private static final String TEST_CREDENTIALS =
            """
            {"type":"authorized_user","client_id":"test","client_secret":"test","refresh_token":"test"}
            """;

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withPropertyValues("fcm.provider=firebase")
                    .withBean(ObjectMapper.class)
                    .withBean(
                            PolicePhonePersistenceService.class,
                            () -> mock(PolicePhonePersistenceService.class))
                    .withUserConfiguration(
                            FirebaseAdminFcmConfiguration.class, FirebaseFcmDispatcher.class);

    @Test
    @DisplayName("fcm.provider가 firebase이면 설정한 프로젝트로 10초까지 기다리는 발송 bean이 만들어진다")
    void context_whenProviderIsFirebase_createsSenderForProject() {
        contextRunner
                .withPropertyValues(
                        "fcm.firebase.project-id=test-project",
                        "fcm.firebase.credentials-json-base64=" + base64(TEST_CREDENTIALS))
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(FcmDispatcherPort.class);
                            assertThat(context.getBean(FirebaseFcmSender.class))
                                    .extracting("sendUri", "requestTimeout")
                                    .containsExactly(
                                            sendUri("test-project"), Duration.ofSeconds(10));
                        });
    }

    @Test
    @DisplayName("프로젝트 ID를 설정하지 않으면 서비스 계정의 프로젝트와 FCM scope를 쓴다")
    void context_whenProjectIdMissing_usesServiceAccountProject(@TempDir Path directory)
            throws Exception {
        Path credentials =
                Files.writeString(directory.resolve("credentials.json"), serviceAccount());

        contextRunner
                .withPropertyValues("fcm.firebase.credentials-location=" + credentials)
                .run(
                        context ->
                                assertThat(context.getBean(FirebaseFcmSender.class))
                                        .extracting("sendUri", "credentials.scopes")
                                        .containsExactly(
                                                sendUri("account-project"),
                                                Set.of(
                                                        "https://www.googleapis.com/auth/firebase.messaging")));
    }

    @Test
    @DisplayName("프로젝트 ID를 알 수 없으면 서버가 시작되지 않는다")
    void context_whenProjectIdUnknown_fails() {
        contextRunner
                .withPropertyValues(
                        "fcm.firebase.credentials-json-base64=" + base64(TEST_CREDENTIALS))
                .run(
                        context ->
                                assertThat(context)
                                        .getFailure()
                                        .rootCause()
                                        .hasMessageContaining("fcm.firebase.project-id"));
    }

    private static URI sendUri(String projectId) {
        return URI.create("https://fcm.googleapis.com/v1/projects/" + projectId + "/messages:send");
    }

    private static String base64(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String serviceAccount()
            throws NoSuchAlgorithmException, JsonProcessingException, IOException {
        byte[] key =
                KeyPairGenerator.getInstance("RSA").generateKeyPair().getPrivate().getEncoded();
        return new ObjectMapper()
                .writeValueAsString(
                        Map.of(
                                "type",
                                "service_account",
                                "project_id",
                                "account-project",
                                "private_key_id",
                                "test",
                                "private_key",
                                "-----BEGIN PRIVATE KEY-----\n"
                                        + Base64.getMimeEncoder().encodeToString(key)
                                        + "\n-----END PRIVATE KEY-----\n",
                                "client_email",
                                "test@example.com",
                                "client_id",
                                "test"));
    }
}
