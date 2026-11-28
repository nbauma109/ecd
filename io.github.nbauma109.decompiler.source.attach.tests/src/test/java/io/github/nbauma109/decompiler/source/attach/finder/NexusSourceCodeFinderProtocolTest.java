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
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import io.github.nbauma109.decompiler.util.EcfHttpClient;
import io.github.nbauma109.decompiler.util.HashUtils;

public class NexusSourceCodeFinderProtocolTest {

    private static final String BASE = "http://localhost:8080";
    private static final String STATUS_THREE = "/service/rest/v1/status";
    private static final String STATUS_TWO = "/service/local/status";
    private static final String ASSETS = "/service/rest/v1/search/assets?sha1=";
    private static final String COMPONENTS = "/service/rest/v1/search?sha1=";
    private static final String IDENTIFY = "/service/local/identify/sha1/";
    private static final String LUCENE = "/service/local/lucene/search?sha1=";
    private static final String CHECKSUM = "0123456789abcdef";
    private static final String MAIN = BASE + "/repository/releases/fixture/library/1/library-1.jar";
    private static final String SOURCES = BASE + "/repository/releases/fixture/library/1/library-1-sources.jar";
    private static final String REDIRECT = BASE
            + "/service/local/artifact/maven/redirect?r=releases&g=fixture&a=library&v=1&e=jar";
    private static final String EMPTY = "{\"items\":[],\"continuationToken\":null}";

    @Rule
    public TemporaryFolder directory = new TemporaryFolder();

    private File binary;
    private File sources;
    private ScriptedClient client;

    @Before
    public void setUp() throws IOException {
        binary = directory.newFile("binary.jar");
        sources = directory.newFile("sources.jar");
        writeJar(binary, "fixture/Example.class", new byte[] { 1, 2, 3 });
        writeJar(sources, "fixture/Example.java", "package fixture; class Example {}"
                .getBytes(StandardCharsets.UTF_8));
        client = new ScriptedClient();
    }

    @Test
    public void nexusThreePrefersSourcesFromPaginatedAssetSearch() {
        client.status.put(BASE + STATUS_THREE, 200);
        client.json.put(BASE + ASSETS + CHECKSUM, """
                {"items":[
                  {"path":"fixture/library/1/library-1.jar","downloadUrl":"%s"},
                  {"path":"invalid"}
                ],"continuationToken":"next page"}
                """.formatted(MAIN));
        client.json.put(BASE + ASSETS + CHECKSUM + "&continuationToken=next+page", """
                {"items":[{"path":"fixture/library/1/library-1-sources.jar","downloadUrl":"%s"}],
                 "continuationToken":null}
                """.formatted(SOURCES));

        assertMatch(newFinder(BASE + "/"), CHECKSUM, SOURCES);
        assertTrue(client.requests.contains(BASE + ASSETS + CHECKSUM + "&continuationToken=next+page"));
        assertFalse(client.requests.contains(BASE + COMPONENTS + CHECKSUM));
    }

    @Test
    public void nexusThreeFallsBackToComponentsAndPrefersSources() {
        client.status.put(BASE + STATUS_THREE, 200);
        client.json.put(BASE + ASSETS + CHECKSUM, EMPTY);
        client.json.put(BASE + COMPONENTS + CHECKSUM, """
                {"items":[
                  {"group":"fixture","name":"ignored","version":"1","assets":null},
                  {"group":"fixture","name":"library","version":"1","assets":[
                    {"path":"main","downloadUrl":"%s"},
                    {"path":"source","downloadUrl":"%s"},
                    {"path":"missing-url"}
                  ]}
                ]}
                """.formatted(MAIN, SOURCES));

        assertMatch(newFinder(BASE), CHECKSUM, SOURCES);
        assertTrue(client.requests.contains(BASE + COMPONENTS + CHECKSUM));
    }

    @Test
    public void nexusThreeUpgradesMainArchiveToExistingSourceArchive() {
        client.status.put(BASE + STATUS_THREE, 200);
        client.status.put(SOURCES, 200);
        client.json.put(BASE + ASSETS + CHECKSUM, """
                {"items":[{"path":"fixture/library/1/library-1.jar","downloadUrl":"%s"}]}
                """.formatted(MAIN));

        assertMatch(newFinder(BASE), CHECKSUM, SOURCES);
        assertTrue(client.requests.contains(SOURCES));
    }

    @Test
    public void nexusTwoIdentifyBuildsSourceRedirect() {
        client.status.put(BASE + STATUS_TWO, 200);
        client.status.put(REDIRECT + "&c=sources", 200);
        client.json.put(BASE + IDENTIFY + CHECKSUM, """
                {"repositoryId":"releases","groupId":"fixture","artifactId":"library","version":"1"}
                """);

        assertMatch(newFinder(BASE), CHECKSUM, REDIRECT + "&c=sources");
        assertFalse(client.requests.contains(BASE + LUCENE + CHECKSUM));
    }

    @Test
    public void nexusTwoLuceneFallbackUsesMainRedirectWhenSourcesAreUnavailable() {
        client.status.put(BASE + STATUS_TWO, 200);
        client.status.put(REDIRECT, 200);
        client.json.put(BASE + IDENTIFY + CHECKSUM, "{}");
        client.json.put(BASE + LUCENE + CHECKSUM, """
                {"data":[
                  {"groupId":"fixture"},
                  {"latestReleaseRepositoryId":"releases","groupId":"fixture","artifactId":"library","version":"1"}
                ]}
                """);

        assertMatch(newFinder(BASE), CHECKSUM, REDIRECT);
        assertTrue(client.requests.contains(REDIRECT + "&c=sources"));
        assertTrue(client.requests.contains(REDIRECT));
    }

    @Test
    public void discoversNexusContextPathAndComputesMissingChecksum() {
        String context = BASE + "/nexus";
        String checksum = HashUtils.sha1Hash(binary);
        client.status.put(context + STATUS_THREE, 200);
        client.json.put(context + ASSETS + checksum, """
                {"items":[{"path":"fixture/library/1/library-1-sources.jar","downloadUrl":"%s"}]}
                """.formatted(SOURCES));

        assertMatch(newFinder(BASE), null, SOURCES);
        assertTrue(client.requests.contains(BASE + STATUS_TWO));
        assertTrue(client.requests.contains(context + ASSETS + checksum));
    }

    @Test
    public void unknownRepositoryReturnsNoCandidatesAndTriesBothFamilies() {
        NexusSourceCodeFinder finder = newFinder(BASE);
        List<SourceFileResult> results = new ArrayList<>();

        finder.find(binary.getAbsolutePath(), CHECKSUM, results);

        assertTrue(results.isEmpty());
        assertTrue(client.requests.contains(BASE + ASSETS + CHECKSUM));
        assertTrue(client.requests.contains(BASE + "/nexus" + ASSETS + CHECKSUM));
        assertTrue(client.requests.contains(BASE + LUCENE + CHECKSUM));
        assertTrue(client.requests.contains(BASE + "/nexus" + LUCENE + CHECKSUM));
    }

    @Test
    public void canceledAndMissingBinaryRequestsDoNotContactRepository() {
        NexusSourceCodeFinder finder = newFinder(BASE);
        List<SourceFileResult> results = new ArrayList<>();
        finder.find(null, null, results);
        finder.cancel();
        finder.find(binary.getAbsolutePath(), CHECKSUM, results);

        assertTrue(results.isEmpty());
        assertTrue(client.requests.isEmpty());
    }

    private NexusSourceCodeFinder newFinder(String base) {
        return new FixtureFinder(base, client, sources);
    }

    private void assertMatch(NexusSourceCodeFinder finder, String checksum, String expectedUrl) {
        List<SourceFileResult> results = new ArrayList<>();
        finder.find(binary.getAbsolutePath(), checksum, results);
        assertEquals(1, results.size());
        SourceFileResult match = results.get(0);
        assertEquals(sources.getAbsolutePath(), match.getSource());
        assertEquals(binary.getAbsolutePath(), match.getBinFile());
        assertEquals(100, match.getAccuracy());
        assertEquals(expectedUrl, finder.getDownloadUrl());
    }

    private static void writeJar(File jar, String name, byte[] content) throws IOException {
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar.toPath()))) {
            output.putNextEntry(new JarEntry(name));
            output.write(content);
            output.closeEntry();
        }
    }

    private static final class FixtureFinder extends NexusSourceCodeFinder {
        private final EcfHttpClient client;
        private final File source;

        private FixtureFinder(String base, EcfHttpClient client, File source) {
            super(base);
            this.client = client;
            this.source = source;
        }

        @Override
        protected EcfHttpClient newHttpClient() {
            return client;
        }

        @Override
        protected File getMavenRepoSourceFile(GAV coordinates) {
            if ("fixture".equals(coordinates.getGroupId())
                    && "library".equals(coordinates.getArtifactId())
                    && "1".equals(coordinates.getVersion())) {
                return source;
            }
            return null;
        }
    }

    private static final class ScriptedClient extends EcfHttpClient {
        private final Map<String, Integer> status = new HashMap<>();
        private final Map<String, String> json = new HashMap<>();
        private final List<String> requests = new ArrayList<>();

        @Override
        public int getStatusCode(String url) {
            requests.add(url);
            return status.getOrDefault(url, 404);
        }

        @Override
        public byte[] downloadToBytes(String url) throws IOException {
            requests.add(url);
            String body = json.get(url);
            if (body == null) {
                throw new IOException("No scripted response for " + url);
            }
            return body.getBytes(StandardCharsets.UTF_8);
        }
    }
}
