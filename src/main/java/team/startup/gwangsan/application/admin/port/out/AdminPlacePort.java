package team.startup.gwangsan.application.admin.port.out;

import java.util.List;

public interface AdminPlacePort {

    List<Integer> placeIdsInHead(Integer headId);

    /** 지점이 없으면 PlaceNotFound. */
    Integer requirePlace(Integer placeId);

    /** 동 이름으로 동 ID 를 찾는다. 없으면 DongNotFound. */
    Integer requireDongIdByName(String dongName);
}
