package io.github.lj0x3f.kindlebrief;

import java.time.LocalDate;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/briefs")
public class BriefController {

    private final BriefService service;
    private final BriefRepository repository;
    private final EpubRenderer epub;

    public BriefController(BriefService service, BriefRepository repository, EpubRenderer epub) {
        this.service = service;
        this.repository = repository;
        this.epub = epub;
    }

    /** Runs the daily job now. It takes a minute or two when a brief has to be written. */
    @PostMapping
    public BriefService.Result run(@RequestParam(defaultValue = "false") boolean newVersion) {
        return service.run(newVersion);
    }

    @GetMapping
    public List<Brief> recent() {
        return repository.findRecent(30);
    }

    @GetMapping("/{date}/{version}")
    public Brief one(@PathVariable LocalDate date, @PathVariable int version) {
        return repository.find(date, version).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/{date}/{version}/epub")
    public ResponseEntity<byte[]> download(@PathVariable LocalDate date, @PathVariable int version) {
        Brief brief = one(date, version);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "application/epub+zip")
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(brief.fileName()).build().toString())
                .body(epub.render(brief));
    }

    @ExceptionHandler
    ProblemDetail alreadyRunning(BriefService.AlreadyRunningException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }
}
