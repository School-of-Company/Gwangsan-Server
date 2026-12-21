package team.startup.gwangsan.adapter.security.auth;

import lombok.AllArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import team.startup.gwangsan.application.member.data.MemberAccount;
import team.startup.gwangsan.domain.member.model.MemberStatus;

@AllArgsConstructor
public class MemberDetails implements UserDetails {

    private final MemberAccount member;

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(member.role().name()));
    }

    @Override
    public String getPassword() {
        return member.passwordHash();
    }

    @Override
    public String getUsername() {
        return member.phoneNumber();
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        // 정지·승인 대기·탈퇴 회원은 이미 발급된 access token 으로도 인증되지 않는다.
        return member.status() == MemberStatus.ACTIVE;
    }

    public MemberAccount getMember() {
        return member;
    }
}

