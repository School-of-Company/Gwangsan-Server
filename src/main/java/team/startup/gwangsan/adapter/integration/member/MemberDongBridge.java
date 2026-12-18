package team.startup.gwangsan.adapter.integration.member;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import team.startup.gwangsan.application.dong.data.DongResult;
import team.startup.gwangsan.application.dong.port.in.DongQuery;
import team.startup.gwangsan.application.member.port.out.ResolveDongPort;
import team.startup.gwangsan.domain.auth.exception.DongNotFoundException;

/** 회원 본인 동 변경에서 쓰는 동 이름→id 확인. dong 공개 query 를 쓴다. */
@Component
@RequiredArgsConstructor
public class MemberDongBridge implements ResolveDongPort {

    private final DongQuery dongQuery;

    @Override
    public Integer requireIdByName(String dongName) {
        return dongQuery.findByName(dongName)
                .map(DongResult::id)
                .orElseThrow(DongNotFoundException::new);
    }
}
