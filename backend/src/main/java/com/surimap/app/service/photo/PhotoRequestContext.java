package com.surimap.app.service.photo;

import com.surimap.global.auth.FieldWriteContext;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PhotoRequestContext {

    private FieldWriteContext authentication;
    private String idempotencyKey;
}
