package team.startup.gwangsan.domain.admin.policy;

import team.startup.gwangsan.domain.admin.exception.PlaceAdminLimitExceededException;

/**
 * 지점당 코디네이터(지점 관리자) 정원 정책.
 */
public final class PlaceAdminPolicy {

    public static final int MAX_PLACE_ADMINS_PER_PLACE = 2;

    private PlaceAdminPolicy() {
    }

    public static void validateCapacity(long currentPlaceAdminsExcludingMember) {
        if (currentPlaceAdminsExcludingMember >= MAX_PLACE_ADMINS_PER_PLACE) {
            throw new PlaceAdminLimitExceededException();
        }
    }
}
