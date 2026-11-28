/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.source.attach.finder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class RepositoryFinderProtocolTest {

    private static final String CENTRAL_URL = "https://repo1.maven.org/maven2/fixture/library/1/library-1-sources.jar";
    private static final String JITPACK_URL = "https://jitpack.io/fixture/library/1/library-1-sources.jar";
    private static final String CHECKSUM = "ABC123";
    private static final String BINARY_ENTRY = "fixture/Example.class";

    @Rule
    public TemporaryFolder directory = new TemporaryFolder();

    private File binary;
    private File sources;

    @Before
    public void setUp() throws IOException {
        binary = directory.newFile("library.jar");
        sources = directory.newFile("library-sources.jar");
        writeBinary(false);
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(sources.toPath()))) {
            addEntry(output, "fixture/Example.java", "package fixture; class Example {}");
        }
    }

    @Test
    public void sonatypeParsesDirectVersionAndIgnoresIncompleteComponents() {
        ScriptedSonatype finder = new ScriptedSonatype("""
                {"components":[null, 12, {"namespace":"fixture"}, {"namespace":"fixture",
                    "name":"library","version":"1"}]}
                """);
        assertSource(finder, CHECKSUM, CENTRAL_URL);
        assertEquals("https://central.sonatype.com/api/internal/browse/components", finder.requestUrl);
        assertEquals("{\"size\":20,\"searchTerm\":\"1:abc123\",\"filter\":[]}", finder.payload);
    }

    @Test
    public void sonatypeUsesLatestVersionWhenDirectVersionIsAbsent() {
        ScriptedSonatype finder = new ScriptedSonatype("""
                {"components":[{"namespace":"fixture","name":"library",
                   "latestVersionInfo":{"version":"1"}}]}
                """);
        assertSource(finder, CHECKSUM, CENTRAL_URL);
    }

    @Test
    public void sonatypeFallsBackToEmbeddedCoordinatesAfterInvalidResponse() throws IOException {
        writeBinary(true);
        assertSource(new ScriptedSonatype("not-json"), CHECKSUM, CENTRAL_URL);
        assertSource(new ScriptedSonatype("{\"components\":{}}"), CHECKSUM, CENTRAL_URL);
        assertSource(new ScriptedSonatype(null), CHECKSUM, CENTRAL_URL);
    }

    @Test
    public void sonatypeUsesEmbeddedCoordinatesWithoutChecksum() throws IOException {
        writeBinary(true);
        ScriptedSonatype finder = new ScriptedSonatype(null);
        assertSource(finder, null, CENTRAL_URL);
        assertNull(finder.requestUrl);
    }

    @Test
    public void sonatypeRejectsMissingVersionsAndHonorsCancellation() {
        ScriptedSonatype finder = new ScriptedSonatype("""
                {"components":[{"namespace":"fixture","name":"library","latestVersionInfo":null}]}
                """);
        assertNoSource(finder);
        ScriptedSonatype canceled = new ScriptedSonatype("""
                {"components":[{"namespace":"fixture","name":"library","version":"1"}]}
                """);
        canceled.cancel();
        assertNoSource(canceled);
    }

    @Test
    public void jitpackUsesMatchingLocalSourcesFromEmbeddedCoordinates() throws IOException {
        writeBinary(true);
        assertSource(new LocalJitPack(), CHECKSUM, JITPACK_URL);
    }

    @Test
    public void jitpackRejectsMissingCoordinatesAndHonorsCancellation() throws IOException {
        assertNoSource(new LocalJitPack());
        writeBinary(true);
        JitPackSourceCodeFinder finder = new LocalJitPack();
        finder.cancel();
        assertNoSource(finder);
    }

    private void assertSource(SourceCodeFinder finder, String checksum, String expectedUrl) {
        List<SourceFileResult> results = new ArrayList<>();
        finder.find(binary.getAbsolutePath(), checksum, results);
        assertEquals(1, results.size());
        SourceFileResult match = results.get(0);
        assertEquals(sources.getAbsolutePath(), match.getSource());
        assertEquals(binary.getAbsolutePath(), match.getBinFile());
        assertEquals(100, match.getAccuracy());
        assertEquals(expectedUrl, finder.getDownloadUrl());
    }

    private void assertNoSource(SourceCodeFinder finder) {
        List<SourceFileResult> results = new ArrayList<>();
        finder.find(binary.getAbsolutePath(), CHECKSUM, results);
        assertTrue(results.isEmpty());
        assertNull(finder.getDownloadUrl());
    }

    private void writeBinary(boolean withCoordinates) throws IOException {
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(binary.toPath()))) {
            addEntry(output, BINARY_ENTRY, "fixture");
            if (withCoordinates) {
                addEntry(output, "META-INF/maven/fixture/library/pom.properties",
                        "groupId=fixture\nartifactId=library\nversion=1\n");
            }
        }
    }

    private static void addEntry(JarOutputStream output, String name, String contents) throws IOException {
        output.putNextEntry(new JarEntry(name));
        output.write(contents.getBytes(StandardCharsets.UTF_8));
        output.closeEntry();
    }

    private File sourceFor(GAV coordinates) {
        if ("fixture".equals(coordinates.getGroupId()) && "library".equals(coordinates.getArtifactId())
                && "1".equals(coordinates.getVersion())) {
            return sources;
        }
        throw new AssertionError("Unexpected repository coordinates: " + coordinates);
    }

    private final class ScriptedSonatype extends SonatypeSourceCodeFinder {
        private final String response;
        private String requestUrl;
        private String payload;

        private ScriptedSonatype(String response) {
            this.response = response;
        }

        @Override
        protected String postJson(String url, String body) throws IOException {
            requestUrl = url;
            payload = body;
            if (response == null) {
                throw new IOException("Simulated repository failure");
            }
            return response;
        }

        @Override
        protected File getMavenRepoSourceFile(GAV coordinates) {
            return sourceFor(coordinates);
        }
    }

    private final class LocalJitPack extends JitPackSourceCodeFinder {
        @Override
        protected File getMavenRepoSourceFile(GAV coordinates) {
            return sourceFor(coordinates);
        }
    }
}
