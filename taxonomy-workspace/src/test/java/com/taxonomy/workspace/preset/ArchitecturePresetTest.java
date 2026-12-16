package com.taxonomy.workspace.preset;

import com.taxonomy.dsl.command.ArchitectureBuildingBlocks;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisRequest;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.taxonomy.workspace.preset.ArchitecturePresetCli.*;
import static org.assertj.core.api.Assertions.*;

class ArchitecturePresetTest {
    @TempDir Path temp;
    private Path registry, manifest, office;
    private String original, v1;

    @BeforeEach
    void setUp() throws Exception {
        Path samples = Path.of("presets");
        if (!Files.isDirectory(samples)) samples = Path.of("..", "presets");
        original = Files.readString(samples.resolve("municipal/architecture-preset.yaml"));
        registry = temp.resolve("registry");
        manifest = registry.resolve("presets/municipal/architecture-preset.yaml");
        Files.createDirectories(manifest.getParent());
        v1 = publish(original);
        for (String id : new String[]{"registry-office", "transport"}) {
            Path project = Files.createDirectory(temp.resolve(id));
            Files.copy(samples.resolve("examples").resolve(id).resolve(PROJECT), project.resolve(PROJECT));
        }
        office = temp.resolve("registry-office");
    }

    private String publish(String source) throws Exception {
        Files.writeString(manifest, source);
        try (Git git = Git.init().setDirectory(registry.toFile()).call()) {
            git.add().addFilepattern("presets").call();
            return git.commit().setAuthor("Team", "team@example.org").setCommitter("Team", "team@example.org")
                    .setMessage("Publish preset").call().name();
        }
    }

    private Preview preview(String commit, Path project) throws IOException {
        return run("preview", registry.toString(), commit, project.toString());
    }

    private Path apply(String commit, Path project, String token, String folder) throws IOException {
        Path destination = temp.resolve(folder);
        run("apply", registry.toString(), commit, project.toString(), token, destination.toString());
        return destination;
    }

    @Test
    void twoProjectsUseTheSamePinnedGitObjectAndReceiveSeparateModelsAndAnalysisRequests() throws Exception {
        Files.writeString(manifest, "uncommitted edits ignored");
        var first = preview(v1, office);
        assertThat(first.next().commit()).isEqualTo(v1);
        assertThat(first.token()).matches("[0-9a-f]{64}");
        assertThat(office.resolve(MODEL)).doesNotExist();
        Path output = apply(v1, office, first.token(), "one");
        Path other = temp.resolve("transport");
        var second = preview(v1, other);
        assertThat(second.next().sha256()).isEqualTo(first.next().sha256());
        assertThat(second.token()).isNotEqualTo(first.token());
        Path two = apply(v1, other, second.token(), "two");
        String model = Files.readString(output.resolve(MODEL));
        assertThat(model).contains("Personenstandsakten", v1).doesNotContain("Fahrzeugakten");
        assertThat(Files.readString(two.resolve(MODEL))).contains("Fahrzeugakten", "Löschfrist").doesNotContain("Personenstandsakten");
        assertThat(ArchitectureBuildingBlocks.publication(model, "archive", "1.0").graphDsl()).contains("Personenstandsakten");
        var request = JsonMapper.builder().build().readValue(Files.readString(output.resolve(ANALYSIS)), AnalysisRequest.class);
        assertThat(request.getBusinessText()).startsWith("Das Standesamt").doesNotContain("Prompt");
        assertThat(request.getProvider()).isEqualTo("CUSTOM_OPENAI");
        assertThat(Files.readString(output.resolve(ANALYSIS))).doesNotContain("kommunal/architektur", "pilot-1");
        assertThat(request.getAnalysisLanguage()).isEqualTo(AnalysisLanguage.GERMAN);
        assertThat(request.getAnalysisScope().taxonomyRoots()).containsExactly("BP", "UA");
        assertThat(request.getAnalysisScope().architectureFragments()).isTrue();
        assertThat(request.isCandidateReview()).isFalse();
        assertThat(preview(v1, output).model()).isEmpty();
        assertThatThrownBy(() -> apply(v1, office, first.token(), "one")).isInstanceOf(FileAlreadyExistsException.class);
    }

    @Test
    void exposesMaskedDefaultsAndPreservesUnrelatedLocalModelChangesDuringUpgrade() throws Exception {
        Path project = apply(v1, office, preview(v1, office).token(), "first");
        Path model = project.resolve(MODEL);
        // Edit the live element only. The block's frozen publication also contains the original title.
        String edited = Files.readString(model).replaceFirst("Dokumentenspeicher", "Lokaler Speicher");
        Files.writeString(model, edited);
        String v2 = publish(original.replace("1.0", "2.0").replace("Verwaltungsakten", "Amtliche Akten")
                .replace("revisionssicher", "verschlüsselt").replace("pilot-1", "pilot-2"));
        var preview = preview(v2, project);
        assertThat(preview.conflicts()).isEmpty();
        assertThat(preview.settings()).filteredOn(x -> x.path().equals("/analysis/modelRevision"))
                .singleElement().satisfies(x -> assertThat(x.newEffective().asString()).isEqualTo("pilot-2"));
        assertThat(preview.settings()).filteredOn(x -> x.path().equals("/lexicon/records")).singleElement().satisfies(x -> {
            assertThat(x.oldDefault().asString()).isEqualTo("Verwaltungsakten");
            assertThat(x.newDefault().asString()).isEqualTo("Amtliche Akten");
            assertThat(x.newEffective().asString()).isEqualTo("Personenstandsakten");
            assertThat(x.overridden()).isTrue();
        });
        Path updated = apply(v2, project, preview.token(), "second");
        String merged = Files.readString(updated.resolve(MODEL));
        assertThat(merged).contains("Lokaler Speicher", "verschlüsselt", "Personenstandsakten", v2,
                "model:kommunal/architektur@pilot-2");
        assertThat(ArchitectureBuildingBlocks.publication(merged, "archive", "2.0").graphDsl()).contains("verschlüsselt");
        assertThat(Files.readString(model)).isEqualTo(edited);
    }

    @Test
    void refusesStalePreviewAndSameFieldModelConflict() throws Exception {
        Path project = apply(v1, office, preview(v1, office).token(), "first");
        String v2 = publish(original.replace("1.0", "2.0").replace("Dokumentenspeicher", "Zentraler Speicher"));
        var prior = preview(v2, project);
        Path model = project.resolve(MODEL);
        Files.writeString(model, Files.readString(model) + "\n");
        assertThatThrownBy(() -> apply(v2, project, prior.token(), "blocked")).hasMessageContaining("stale");
        Files.writeString(model, Files.readString(model).replaceFirst("Dokumentenspeicher", "Lokal"));
        var conflict = preview(v2, project);
        assertThat(conflict.token()).isNull();
        assertThat(conflict.conflicts()).anySatisfy(c -> assertThat(c.propertyKey()).isEqualTo("title"));
        assertThatThrownBy(() -> apply(v2, project, prior.token(), "blocked")).hasMessageContaining("conflicts");
        assertThat(temp.resolve("blocked")).doesNotExist();
    }

    @Test
    void rejectsTamperedBaselineMovingRefsRepublishedVersionsAndUnknownOverridePaths() throws Exception {
        assertThatThrownBy(() -> preview("HEAD", office)).hasMessageContaining("commit SHA");
        Path project = apply(v1, office, preview(v1, office).token(), "first");
        String different = publish(original.replace("Dokumentenspeicher", "Anderer Speicher"));
        assertThatThrownBy(() -> preview(different, project)).hasMessageContaining("new preset version");
        var lock = project.resolve(LOCK);
        Files.writeString(lock, Files.readString(lock).replace("Personenstandsakten", "Falsche Akten"));
        assertThatThrownBy(() -> preview(v1, project)).hasMessageContaining("baseline");
        var yaml = office.resolve(PROJECT);
        Files.writeString(yaml, Files.readString(yaml).replace("/lexicon/records", "/id"));
        assertThatThrownBy(() -> preview(v1, office)).hasMessageContaining("unsupported override");
    }

    @Test
    void rejectsDuplicateKeysUnknownRootsAndUnrecognisedFields() {
        for (String invalid : new String[]{original + "\nid: wrong", original.replace("[BP, UA]", "[UNKNOWN]"),
                original + "\nunexpected: true", original.replace("CUSTOM_OPENAI", "!!java.util.Date {}")})
            assertThatThrownBy(() -> PresetSource.yaml(invalid, ArchitecturePreset.class))
                    .isInstanceOf(RuntimeException.class);
    }
}
