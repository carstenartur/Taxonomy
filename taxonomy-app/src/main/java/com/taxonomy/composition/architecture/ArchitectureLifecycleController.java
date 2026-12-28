package com.taxonomy.composition.architecture;

import com.taxonomy.composition.architecture.ArchitectureLifecycleService.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Operation;
import java.io.IOException;

@RestController
@com.taxonomy.shared.features.ConditionalOnFeature("portfolio")
@RequestMapping("/api/architecture/lifecycle")
public class ArchitectureLifecycleController {
    private final ArchitectureLifecycleService service; private final LifecycleHttpContext contexts;
    public ArchitectureLifecycleController(ArchitectureLifecycleService service,LifecycleHttpContext contexts){this.service=service;this.contexts=contexts;}
    @GetMapping
    @Operation(summary="Read requirement realization at the exact selected architecture stand",description="Historical commits and semantic revisions are read-only and never overlaid with current portfolio records.")
    public ResponseEntity<Overview> overview(@RequestParam(required=false) String repositoryId,@RequestParam(required=false) String workspaceScopeKey,
            @RequestParam(required=false) String branch,@RequestParam(required=false) String commit,@RequestParam(required=false) Long revision) throws IOException {
        var result=service.overview(contexts.resolve(repositoryId,workspaceScopeKey,branch),commit,revision);
        if(!LifecycleHttpContext.mayEdit()) result=result.readOnly();
        return LifecycleHttpContext.response(result.context()).header("X-Taxonomy-Source",result.source()).body(result);
    }
    @GetMapping("/impact-comparison")
    @Operation(summary="Compare one requirement's evidence and candidate impact paths between Git checkpoints",
            description="Both commits must be reachable from the selected branch. Returns changed related model blocks only. "
                    + "A truncated path result is incomplete. Does not publish or edit the workspace.")
    public ResponseEntity<ImpactComparison> compareImpact(@RequestParam String before, @RequestParam String after,
            @RequestParam String requirementId, @RequestParam(required=false) String repositoryId,
            @RequestParam(required=false) String workspaceScopeKey, @RequestParam(required=false) String branch)
            throws IOException {
        var context = contexts.resolveForRead(repositoryId, workspaceScopeKey, branch);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.compareImpact(context, before, after, requirementId));
    }

    @PostMapping("/brief/requirements/preview")
    @Operation(summary="Preview the complete set of version-bound requirements for the architecture brief",
            description="Checks each requirement and its exact supporting excerpt in the current portfolio scope and returns the proposed change.")
    public ResponseEntity<ScopePreview> previewScope(@RequestBody ScopeRequest request,
            @RequestHeader(value=HttpHeaders.IF_MATCH,required=false) String ifMatch,
            @RequestHeader(value=HttpHeaders.IF_NONE_MATCH,required=false) String ifNoneMatch) throws IOException {
        LifecycleHttpContext.requireRevision(request.context(), ifMatch, ifNoneMatch);
        var result = service.previewScope(contexts.resolve(), request);
        return LifecycleHttpContext.response(result.context()).body(result);
    }

    @PostMapping("/brief/requirements")
    @Operation(summary="Accept and checkpoint reviewed architecture brief requirement assignments",
            description="Revalidates every version and excerpt under the project and editor locks before replacing the scoped requirements atomically.")
    public ResponseEntity<Publication> acceptScope(@RequestBody ScopeRequest request,
            @RequestHeader(value=HttpHeaders.IF_MATCH,required=false) String ifMatch,
            @RequestHeader(value=HttpHeaders.IF_NONE_MATCH,required=false) String ifNoneMatch) throws IOException {
        LifecycleHttpContext.requireRevision(request.context(), ifMatch, ifNoneMatch);
        var result = service.acceptScope(contexts.resolve(), request);
        return LifecycleHttpContext.response(result.context()).body(result);
    }

    @PostMapping("/realizations/preview")
    @Operation(summary="Preview an exact requirement realization review",description="Checks the requirement text version, contribution project and selected architecture dependencies without writing.")
    public ResponseEntity<ReviewPreview> preview(@RequestBody Request request,@RequestHeader(value=HttpHeaders.IF_MATCH,required=false) String ifMatch,
            @RequestHeader(value=HttpHeaders.IF_NONE_MATCH,required=false) String ifNoneMatch) throws IOException {
        LifecycleHttpContext.requireRevision(request.context(),ifMatch,ifNoneMatch);
        var result=service.preview(contexts.resolve(),request);return LifecycleHttpContext.response(result.context()).body(result);
    }
    @PostMapping("/realizations")
    @Operation(summary="Accept a reviewed requirement realization and checkpoint it",description="Requires the exact preview fingerprint and revision; retries retain the original command identity and Git publication state.")
    public ResponseEntity<Publication> accept(@RequestBody Request request,@RequestHeader(value=HttpHeaders.IF_MATCH,required=false) String ifMatch,
            @RequestHeader(value=HttpHeaders.IF_NONE_MATCH,required=false) String ifNoneMatch) throws IOException {
        LifecycleHttpContext.requireRevision(request.context(),ifMatch,ifNoneMatch);
        var result=service.accept(contexts.resolve(),request);return LifecycleHttpContext.response(result.context()).body(result);
    }
}
