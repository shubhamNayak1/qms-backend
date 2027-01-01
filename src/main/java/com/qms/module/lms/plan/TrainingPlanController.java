package com.qms.module.lms.plan;

import com.qms.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import com.qms.common.product.ClientStaffOnly;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.web.multipart.MultipartFile;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/lms/plan")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class TrainingPlanController {

    private static final String PLANNER = "@trainingPlanAccess.plan()";

    private final JobRoleService      roles;
    private final TrainingPlanService plan;
    private final TrainingPlanAccess  access;
    private final PracticalCheckService  checks;
    private final EarlierTrainingService earlier;

    public record Note(String note) {}

    @GetMapping("/rights")
    public ResponseEntity<ApiResponse<Map<String, Object>>> rights() { return ApiResponse.ok(Map.of("plan", access.plan())); }

    @GetMapping("/people")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> people() { return ApiResponse.ok(plan.people()); }

    // ── Job roles ──

    @GetMapping("/job-roles")
    @PreAuthorize(PLANNER)
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> list() { return ApiResponse.ok(roles.list()); }

    @GetMapping("/job-roles/{id}")
    @PreAuthorize(PLANNER)
    public ResponseEntity<ApiResponse<Map<String, Object>>> get(@PathVariable Long id) { return ApiResponse.ok(roles.get(id)); }

    @PostMapping("/job-roles")
    @PreAuthorize(PLANNER)
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(@RequestBody JobRoleService.Input in) { return ApiResponse.ok(roles.save(null, in)); }

    @PutMapping("/job-roles/{id}")
    @PreAuthorize(PLANNER)
    public ResponseEntity<ApiResponse<Map<String, Object>>> save(@PathVariable Long id, @RequestBody JobRoleService.Input in) { return ApiResponse.ok(roles.save(id, in)); }

    @PostMapping("/job-roles/{id}/assign")
    @PreAuthorize(PLANNER)
    public ResponseEntity<ApiResponse<Map<String, Integer>>> assign(@PathVariable Long id) { return ApiResponse.ok(Map.of("assigned", roles.assignMissing(id))); }

    // ── Yearly needs (rows are limited to what the person may see) ──

    @GetMapping("/needs")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> needs(@RequestParam int year) { return ApiResponse.ok(plan.needs(year)); }

    @PostMapping("/needs")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> propose(@RequestBody TrainingPlanService.NeedInput in) { return ApiResponse.ok(Map.of("added", plan.propose(in))); }

    @PostMapping("/needs/{id}/decision")
    @PreAuthorize(PLANNER)
    public ResponseEntity<ApiResponse<Void>> decide(@PathVariable Long id, @RequestBody TrainingPlanService.Decision d) { plan.decide(id, d); return ApiResponse.ok("Saved", null); }

    // ── Trainers ──

    @GetMapping("/trainers")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> trainers(@RequestParam(required = false) Long programId) { return ApiResponse.ok(plan.trainers(programId)); }

    @PostMapping("/trainers")
    @PreAuthorize(PLANNER)
    public ResponseEntity<ApiResponse<Void>> addTrainer(@RequestBody TrainingPlanService.TrainerInput in) { plan.saveTrainer(null, in); return ApiResponse.ok("Saved", null); }

    @PutMapping("/trainers/{id}")
    @PreAuthorize(PLANNER)
    public ResponseEntity<ApiResponse<Void>> saveTrainer(@PathVariable Long id, @RequestBody TrainingPlanService.TrainerInput in) { plan.saveTrainer(id, in); return ApiResponse.ok("Saved", null); }

    // ── Practical checks ──

    @GetMapping("/checks")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> waiting() { return ApiResponse.ok(checks.waiting()); }

    @GetMapping("/enrollments/{id}/checks")
    @PreAuthorize("@enrollmentOwnerChecker.mayRead(#id)")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> checksOf(@PathVariable Long id) { return ApiResponse.ok(checks.history(id)); }

    @PostMapping("/enrollments/{id}/ask-check")
    @PreAuthorize("@enrollmentOwnerChecker.check(#id, authentication)")
    public ResponseEntity<ApiResponse<Void>> askCheck(@PathVariable Long id) { checks.ask(id); return ApiResponse.ok("Your trainer and department head are asked to check", null); }

    @PostMapping("/enrollments/{id}/checks")
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<Void>> recordCheck(@PathVariable Long id, @RequestBody PracticalCheckService.Input in) { checks.record(id, in); return ApiResponse.ok("Check saved", null); }

    // ── Earlier and outside training (rows are limited to what the person may see) ──

    @GetMapping("/earlier")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> earlier() { return ApiResponse.ok(earlier.list()); }

    @PostMapping(value = "/earlier", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<Map<String, Long>>> addEarlier(@RequestPart("data") EarlierTrainingService.Input in, @RequestPart(value = "file", required = false) MultipartFile file) {
        return ApiResponse.created("Saved", Map.of("id", earlier.add(in, file)));
    }

    @PostMapping("/earlier/{id}/decision")
    @PreAuthorize(PLANNER)
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<Void>> decideEarlier(@PathVariable Long id, @RequestBody EarlierTrainingService.Decision d) { earlier.decide(id, d); return ApiResponse.ok("Saved", null); }

    @GetMapping("/earlier/{id}/files/{fileId}")
    @PreAuthorize("@enrollmentOwnerChecker.mayReadUser(@earlierTrainingService.personOf(#id)) or @trainingPlanAccess.plan()")
    public ResponseEntity<byte[]> earlierFile(@PathVariable Long id, @PathVariable Long fileId) {
        var f = earlier.file(id, fileId);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM).header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(f.name(), StandardCharsets.UTF_8).build().toString()).body(f.data());
    }

    // ── One-to-one, training record ──

    @PostMapping("/enrollments/{id}/coached")
    public ResponseEntity<ApiResponse<Void>> coached(@PathVariable Long id, @RequestBody Note body) { plan.coached(id, body.note()); return ApiResponse.ok("Saved", null); }

    @GetMapping("/records/{userId}/pdf")
    @PreAuthorize("@enrollmentOwnerChecker.mayReadUser(#userId) or @trainingPlanAccess.plan()")
    public ResponseEntity<byte[]> record(@PathVariable Long userId) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"training-record-" + userId + ".pdf\"").body(plan.recordPdf(userId));
    }
}
