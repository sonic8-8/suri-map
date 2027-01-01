package com.surimap.global.auth;

import com.surimap.common.auth.AccountType;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.OrganizationType;
import java.util.Collection;
import java.util.Objects;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;

public class SuriMapPrincipal extends AbstractAuthenticationToken {

    private final String accountId;
    private final AccountType accountType;
    private final OrganizationType organizationType;
    private final Channel channel;
    private final String policePhoneId;

    public SuriMapPrincipal(
            String accountId,
            AccountType accountType,
            OrganizationType organizationType,
            Channel channel,
            String policePhoneId,
            Collection<? extends GrantedAuthority> authorities) {
        super(authorities);
        this.accountId = Objects.requireNonNull(accountId, "accountId must not be null");
        this.accountType = Objects.requireNonNull(accountType, "accountType must not be null");
        this.organizationType =
                Objects.requireNonNull(organizationType, "organizationType must not be null");
        this.channel = Objects.requireNonNull(channel, "channel must not be null");
        this.policePhoneId = policePhoneId;
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return null;
    }

    @Override
    public Object getPrincipal() {
        return accountId;
    }

    public String getAccountId() {
        return accountId;
    }

    public AccountType getAccountType() {
        return accountType;
    }

    public OrganizationType getOrganizationType() {
        return organizationType;
    }

    public Channel getChannel() {
        return channel;
    }

    public String getPolicePhoneId() {
        return policePhoneId;
    }
}
