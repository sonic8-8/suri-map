package com.surimap.global.auth;

import java.util.UUID;

public record FieldWriteContext(UUID accountId, String channel, UUID policePhoneId) {}
