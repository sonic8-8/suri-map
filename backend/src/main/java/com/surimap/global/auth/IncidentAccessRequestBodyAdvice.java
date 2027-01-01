package com.surimap.global.auth;

import java.lang.reflect.Type;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

@RestControllerAdvice
public class IncidentAccessRequestBodyAdvice extends RequestBodyAdviceAdapter {

    private final IncidentAccessPort incidentAccessPort;

    public IncidentAccessRequestBodyAdvice(ObjectProvider<IncidentAccessPort> incidentAccessPort) {
        this.incidentAccessPort = incidentAccessPort.getIfAvailable(IncidentAccessPort::denyAll);
    }

    @Override
    public boolean supports(
            MethodParameter methodParameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        var requireIncidentAccess =
                methodParameter.getMethodAnnotation(RequireIncidentAccess.class);
        return requireIncidentAccess != null
                && requireIncidentAccess.value() == IncidentIdSource.BODY;
    }

    @Override
    public Object afterBodyRead(
            Object body,
            HttpInputMessage inputMessage,
            MethodParameter parameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        if (body != null) {
            incidentAccessPort.checkAccess(
                    GuardInterceptor.resolveAuthentication(),
                    ((IncidentTargetRequest) body).incidentId());
        }
        return body;
    }
}
