package com.xpsb.eip.web.dto;

/** The version of the entry the form read, for a write that needs nothing else (Phase 13.4). */
public record VersionRequest(Long version) {
}
