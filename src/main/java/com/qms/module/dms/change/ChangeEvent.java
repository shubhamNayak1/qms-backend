package com.qms.module.dms.change;

import java.util.Set;

/** News about a change request for these people; the actor is left out. */
public record ChangeEvent(Long requestId, String number, String title, String headline, String message, String note, Set<Long> people, Long actorId) {}
