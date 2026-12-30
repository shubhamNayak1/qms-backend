package com.qms.module.dms.personal;

import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.common.util.ZoneIds;
import com.qms.module.dms.access.Me;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** One's own favourites and saved searches: preferences, not records, so they need no signature. */
@RestController
@RequestMapping("/api/v1/dms/my")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class PersonalController {

    private static final int MOST = 30;

    private final FavouriteRepository   favourites;
    private final SavedSearchRepository searches;

    public record Mark(@NotBlank @Size(max = 40) String docNumber, boolean on) {}
    public record Search(@NotBlank(message = "Enter a name") @Size(max = 100, message = "The name can have up to 100 characters") String name, @NotBlank @Size(max = 4000) String query) {}
    public record SearchView(Long id, String name, String query) {}

    @PutMapping("/favourites")
    public ResponseEntity<ApiResponse<Boolean>> mark(@Valid @RequestBody Mark body) {
        Favourite f = favourites.findByUserIdAndDocNumber(Me.id(), body.docNumber())
                .orElseGet(() -> Favourite.builder().userId(Me.id()).docNumber(body.docNumber()).build());
        f.setActive(body.on());
        f.setChangedAt(ZoneIds.nowApp());
        favourites.save(f);
        return ApiResponse.ok(body.on());
    }

    @GetMapping("/searches")
    public ResponseEntity<ApiResponse<List<SearchView>>> searches() { return ApiResponse.ok(list()); }

    /** Saving under the same name replaces the search. */
    @PostMapping("/searches")
    public ResponseEntity<ApiResponse<List<SearchView>>> save(@Valid @RequestBody Search body) {
        String name = body.name().trim();
        List<SavedSearch> mine = searches.findByUserIdAndActiveTrueOrderByNameAsc(Me.id());
        SavedSearch s = mine.stream().filter(x -> x.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
        if (s == null) {
            if (mine.size() >= MOST) throw AppException.badRequest("You can keep up to " + MOST + " searches. Remove one first.");
            s = SavedSearch.builder().userId(Me.id()).build();
        }
        s.setName(name);
        s.setQuery(body.query());
        s.setActive(true);
        s.setChangedAt(ZoneIds.nowApp());
        searches.save(s);
        return ApiResponse.ok(list());
    }

    @PostMapping("/searches/{id}/end")
    public ResponseEntity<ApiResponse<List<SearchView>>> end(@PathVariable Long id) {
        SavedSearch s = searches.findById(id).filter(x -> x.getUserId().equals(Me.id())).orElseThrow(() -> AppException.notFound("Search", id));
        s.setActive(false);
        s.setChangedAt(ZoneIds.nowApp());
        searches.save(s);
        return ApiResponse.ok(list());
    }

    private List<SearchView> list() {
        return searches.findByUserIdAndActiveTrueOrderByNameAsc(Me.id()).stream().map(s -> new SearchView(s.getId(), s.getName(), s.getQuery())).toList();
    }
}
