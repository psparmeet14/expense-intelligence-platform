package com.xpsb.eip.web.dto;

import java.time.LocalDate;

/** {@code POST /api/check-in/done}: "week" or "month", and its first day. */
public record CheckInDoneRequest(String kind, LocalDate start) {}
