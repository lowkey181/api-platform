package com.api.apiadmin.util;

import cn.hutool.core.util.StrUtil;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 解析按天筛选的日期范围；非法或空日期返回 null，不添加筛选条件。 */
public final class DateRangeUtil {

    private DateRangeUtil() {
    }

    /** 返回日期当天的起始时间；空或非法日期返回 null。 */
    public static LocalDateTime dayStart(String date) {
        return toDateTime(date, false);
    }

    /** 返回日期当天的结束时间；空或非法日期返回 null。 */
    public static LocalDateTime dayEnd(String date) {
        return toDateTime(date, true);
    }

    private static LocalDateTime toDateTime(String date, boolean endOfDay) {
        if (StrUtil.isBlank(date)) {
            return null;
        }
        try {
            LocalDate day = LocalDate.parse(date.trim());
            return endOfDay ? day.atTime(23, 59, 59) : day.atStartOfDay();
        } catch (Exception e) {
            return null;
        }
    }
}
