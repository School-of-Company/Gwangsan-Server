package team.startup.gwangsan.application.member.port.in;

import team.startup.gwangsan.application.member.data.ReconcileResult;

/** 광산 원장 대사 규칙(R1~R7)을 실행하고 위반 결과를 돌려준다. 읽기만 한다. */
public interface ReconcileGwangsanUseCase {

    ReconcileResult execute();
}
