package team.startup.gwangsan.application.member.port.out;

public interface ResolveDongPort {

    /** 동 이름으로 id 를 찾는다. 없으면 DongNotFoundException. */
    Integer requireIdByName(String dongName);
}
