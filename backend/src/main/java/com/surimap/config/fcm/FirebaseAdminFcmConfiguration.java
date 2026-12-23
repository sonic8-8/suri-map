package com.surimap.config.fcm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;
import com.surimap.client.fcm.FirebaseFcmSender;
import com.surimap.client.fcm.FirebaseHttpV1FcmSender;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

@Configuration
@ConditionalOnProperty(name = "fcm.provider", havingValue = "firebase")
@EnableConfigurationProperties(FirebaseFcmProperties.class)
public class FirebaseAdminFcmConfiguration {

    private static final String MESSAGING_SCOPE =
            "https://www.googleapis.com/auth/firebase.messaging";
    // Firebase 문서의 권장 응답 대기 시간인 10초 이상에 맞춘 값이다.
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final ResourceLoader resourceLoader;

    public FirebaseAdminFcmConfiguration(ResourceLoader resourceLoader) {
        this.resourceLoader = resourceLoader;
    }

    @Bean
    FirebaseFcmSender firebaseFcmSender(
            FirebaseFcmProperties properties, ObjectMapper objectMapper) {
        GoogleCredentials credentials;
        try {
            credentials = loadCredentials(properties);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "failed to load Firebase service account credentials", exception);
        }
        URI sendUri =
                URI.create(
                        "https://fcm.googleapis.com/v1/projects/"
                                + projectId(properties, credentials)
                                + "/messages:send");
        return new FirebaseHttpV1FcmSender(
                credentials.createScoped(MESSAGING_SCOPE), sendUri, REQUEST_TIMEOUT, objectMapper);
    }

    private GoogleCredentials loadCredentials(FirebaseFcmProperties properties) throws IOException {
        if (properties.hasCredentialsJsonBase64()) {
            byte[] decoded = Base64.getDecoder().decode(properties.getCredentialsJsonBase64());
            try (InputStream input = new ByteArrayInputStream(decoded)) {
                return GoogleCredentials.fromStream(input);
            }
        }

        if (properties.hasCredentialsLocation()) {
            try (InputStream input = openCredentialLocation(properties.getCredentialsLocation())) {
                return GoogleCredentials.fromStream(input);
            }
        }

        throw new IllegalStateException(
                "fcm.provider=firebase requires fcm.firebase.credentials-location or "
                        + "fcm.firebase.credentials-json-base64");
    }

    private InputStream openCredentialLocation(String location) throws IOException {
        if (location.startsWith("classpath:") || location.startsWith("file:")) {
            Resource resource = resourceLoader.getResource(location);
            if (!resource.exists()) {
                throw new IllegalStateException(
                        "Firebase credentials resource not found: " + location);
            }
            return resource.getInputStream();
        }
        return Files.newInputStream(Path.of(location));
    }

    private static String projectId(
            FirebaseFcmProperties properties, GoogleCredentials credentials) {
        if (properties.hasProjectId()) {
            return properties.getProjectId();
        }
        if (credentials instanceof ServiceAccountCredentials serviceAccount
                && serviceAccount.getProjectId() != null) {
            return serviceAccount.getProjectId();
        }
        throw new IllegalStateException(
                "fcm.provider=firebase requires fcm.firebase.project-id or "
                        + "project_id in the service account credentials");
    }
}
