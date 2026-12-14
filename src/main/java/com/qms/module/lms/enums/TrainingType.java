package com.qms.module.lms.enums;

/**
 * Top-level classification of a training program.
 *
 *  SCHEDULED  — Instructor-led session with a fixed date, venue/link, and trainer.
 *               Trainee must attend and submit compliance proof.
 *
 *  SELF       — Self-paced. Trainee reads/watches material independently.
 *               Coordinator reviews completion before certificate is issued.
 *
 *  INDUCTION  — New-employee onboarding. Multi-department, requires
 *               HR review then QA Head approval. Generates a TNI on completion.
 */
public enum TrainingType {
    SCHEDULED,
    SELF,
    INDUCTION,
    /* P1 · Batch-9 (TM-7) — TRackQS-aligned extensions.
       SOP       — SOP-driven classroom + read-ack.
       OTJ       — On-the-job training with supervisor sign-off.
       EXTERNAL  — External vendor / regulator / certification course.
       REFRESHER — Periodic re-qualification cycle. */
    SOP,
    OTJ,
    EXTERNAL,
    REFRESHER
}
