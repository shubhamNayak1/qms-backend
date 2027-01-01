package com.qms.module.lms.notify;

/** A training was handed to somebody else: to HR, to QA or for a practical check. */
public record TrainingWaits(Long enrollmentId) {}
