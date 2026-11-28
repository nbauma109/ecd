/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.source.attach.finder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import io.github.nbauma109.decompiler.source.attach.utils.SourceBindingUtil;
import io.github.nbauma109.decompiler.util.EcfHttpClient;

public class MavenCentralProtocolTest {

    private static final String CHECKSUM = "coverage-checksum";
    private static final String EMPTY_RESPONSE = "{\"response\":{\"numFound\":0,\"docs\":[]}}";

    @Rule
    public TemporaryFolder directory = new TemporaryFolder();

    private File binary;
    private File sources;
    private File repositorySource;
    private String artifact;
    private String sourceUrl;

    @Before
    public void setUp() throws IOException {
        artifact = "coverage-" + UUID.randomUUID();
        sourceUrl = "https://search.maven.org/remotecontent?filepath=fixture/" + artifact
                + "/1/" + artifact + "-1-sources.jar";
        binary = directory.newFile("binary.jar");
        sources = directory.newFile("sources.jar");
        repositorySource = new File(directory.getRoot(), "repository/sources.jar");
        writeArchive(binary, "fixture/Example.class", "binary");
        writeArchive(sources, "fixture/Example.java", "package fixture; class Example {}");
    }

    @Test
    public void checksumSearchFindsExistingMatchingLocalSources() throws IOException {
        Files.createDirectories(repositorySource.toPath().getParent());
        Files.copy(sources.toPath(), repositorySource.toPath());
        ScriptedFinder finder = new ScriptedFinder(artifactResponse(), classifierResponse(true));

        assertSource(finder);
        assertQueries(finder);
    }

    @Test
    public void cachedSourceIsPublishedToLocalRepository() throws IOException {
        SourceBindingUtil.saveSourceBindingRecord(sources, UUID.randomUUID().toString(), sourceUrl, sources);
        ScriptedFinder finder = new ScriptedFinder(artifactResponse(), classifierResponse(true));

        assertFalse(repositorySource.exists());
        assertSource(finder);
        assertTrue(repositorySource.isFile());
        assertEquals(-1L, Files.mismatch(sources.toPath(), repositorySource.toPath()));
        assertQueries(finder);
    }

    @Test
    public void cachedSourceReplacesUnrelatedLocalArchive() throws IOException {
        Files.createDirectories(repositorySource.toPath().getParent());
        writeArchive(repositorySource, "fixture/Other.java", "class Other {}");
        SourceBindingUtil.saveSourceBindingRecord(sources, UUID.randomUUID().toString(), sourceUrl, sources);
        ScriptedFinder finder = new ScriptedFinder(artifactResponse(), classifierResponse(true));

        assertSource(finder);
        assertEquals(-1L, Files.mismatch(sources.toPath(), repositorySource.toPath()));
    }

    @Test
    public void artifactWithoutSourcesClassifierDoesNotTriggerDownload() {
        ScriptedFinder finder = new ScriptedFinder(artifactResponse(), classifierResponse(false));
        assertNoSource(finder);
        assertQueries(finder);
    }

    @Test
    public void emptyChecksumResponseStopsBeforeClassifierSearch() {
        ScriptedFinder finder = new ScriptedFinder(EMPTY_RESPONSE, null);
        assertNoSource(finder);
        assertEquals(1, finder.queries.size());
        assertTrue(finder.queries.get(0).contains("1:\"" + CHECKSUM + "\""));
    }

    @Test
    public void failedChecksumOrClassifierRequestsReturnNoResult() {
        ScriptedFinder failedChecksum = new ScriptedFinder(null, null);
        assertNoSource(failedChecksum);
        assertEquals(1, failedChecksum.queries.size());

        ScriptedFinder failedClassifier = new ScriptedFinder(artifactResponse(), null);
        assertNoSource(failedClassifier);
        assertQueries(failedClassifier);
    }

    @Test
    public void cancellationPreventsClassifierSearch() {
        ScriptedFinder finder = new ScriptedFinder(artifactResponse(), classifierResponse(true));
        finder.cancel();
        assertNoSource(finder);
        assertEquals(1, finder.queries.size());
    }

    private void assertSource(ScriptedFinder finder) {
        List<SourceFileResult> results = new ArrayList<>();
        finder.find(binary.getAbsolutePath(), CHECKSUM, results);
        assertEquals(1, results.size());
        SourceFileResult result = results.get(0);
        assertEquals(binary.getAbsolutePath(), result.getBinFile());
        assertEquals(repositorySource.getAbsolutePath(), result.getSource());
        assertEquals(100, result.getAccuracy());
        assertEquals(sourceUrl, finder.getDownloadUrl());
    }

    private void assertNoSource(ScriptedFinder finder) {
        List<SourceFileResult> results = new ArrayList<>();
        finder.find(binary.getAbsolutePath(), CHECKSUM, results);
        assertTrue(results.isEmpty());
        assertNull(finder.getDownloadUrl());
    }

    private void assertQueries(ScriptedFinder finder) {
        assertEquals(2, finder.queries.size());
        assertTrue(finder.queries.get(0).contains("1:\"" + CHECKSUM + "\""));
        assertTrue(finder.queries.get(1).contains(
                "g:\"fixture\" AND a:\"" + artifact + "\" AND v:\"1\" AND l:\"sources\""));
    }

    private String artifactResponse() {
        return """
                {"response":{"numFound":1,"docs":[{"g":"fixture","a":"%s","v":"1"}]}}
                """.formatted(artifact);
    }

    private String classifierResponse(boolean withSources) {
        String classifiers = "[\".jar\"]";
        if (withSources) {
            classifiers = "[\".jar\",\"-sources.jar\"]";
        }
        return """
                {"response":{"numFound":1,"docs":[{"g":"fixture","a":"%s","v":"1","ec":%s}]}}
                """.formatted(artifact, classifiers);
    }

    private static void writeArchive(File file, String entry, String content) throws IOException {
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(file.toPath()))) {
            output.putNextEntry(new JarEntry(entry));
            output.write(content.getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
    }

    private final class ScriptedFinder extends MavenRepoSourceCodeFinder {
        private final String checksumResponse;
        private final String sourcesResponse;
        private final List<String> queries = new ArrayList<>();

        private ScriptedFinder(String checksumResponse, String sourcesResponse) {
            this.checksumResponse = checksumResponse;
            this.sourcesResponse = sourcesResponse;
        }

        @Override
        public File getMavenRepoSourceFile(GAV coordinates) {
            assertEquals("fixture", coordinates.getGroupId());
            assertEquals(artifact, coordinates.getArtifactId());
            assertEquals("1", coordinates.getVersion());
            return repositorySource;
        }

        @Override
        protected EcfHttpClient newHttpClient() {
            return new EcfHttpClient() {
                @Override
                public byte[] downloadToBytes(String url) throws IOException {
                    String decoded = URLDecoder.decode(url, StandardCharsets.UTF_8);
                    queries.add(decoded);
                    String response;
                    if (decoded.contains("1:\"" + CHECKSUM + "\"")) {
                        response = checksumResponse;
                    } else {
                        response = sourcesResponse;
                    }
                    if (response == null) {
                        throw new IOException("Simulated Maven Central request failure");
                    }
                    return response.getBytes(StandardCharsets.UTF_8);
                }
            };
        }
    }
}
