package kr.hojun.policymatch.usage;

import java.time.LocalDate;

/** usage_daily 한 행: (한국 날짜, 지표, 세부)별 횟수. */
public record UsageCount(LocalDate date, String metric, String dim, long count) {}
