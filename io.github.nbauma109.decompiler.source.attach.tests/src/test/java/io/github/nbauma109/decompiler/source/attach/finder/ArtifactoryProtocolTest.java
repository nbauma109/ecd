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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import org.junit.Test;

import io.github.nbauma109.decompiler.util.EcfHttpClient;

public class ArtifactoryProtocolTest {

    private static final String BASE = "https://repository.example.invalid";
    private static final String STORAGE = BASE + "/api/storage/releases/";
    private static final String CHECKSUM = "fixture-checksum";

    @Test
    public void checksumSearchParsesCoordinatesAndIgnoresUnrelatedUris() throws IOException {
        ScriptedFinder finder = new ScriptedFinder("""
                {"results":[
                    {"uri":"%sorg/example/library/1/library-1.jar"},
                    {"uri":"%sorg/example/library/1/library-1.jar"},
                    {"uri":"%s"},
                    {"uri":"%sshort/file.jar"},
                    {}
                ]}
                """.formatted(STORAGE, STORAGE, BASE, STORAGE));

        Set<GAV> results = finder.search(null, null, null, null, CHECKSUM, false);

        assertEquals(BASE + "/api/search/checksum?sha1=" + CHECKSUM, finder.requestUrl);
        assertEquals(1, results.size());
        GAV result = results.iterator().next();
        assertEquals("org.example", result.getGroupId());
        assertEquals("library", result.getArtifactId());
        assertEquals("1", result.getVersion());
        assertNull(result.getArtifactLink());
    }

    @Test
    public void coordinateSearchRetainsArtifactLinksWhenRequested() throws IOException {
        String uri = STORAGE + "fixture/library/1/library-1-sources.jar";
        ScriptedFinder finder = new ScriptedFinder("""
                {"results":[{"uri":"%s"}]}
                """.formatted(uri));

        Set<GAV> results = finder.search("fixture", "library", "1", "sources", null, true);

        assertEquals(BASE + "/api/search/gavc?g=fixture&a=library&v=1&c=sources", finder.requestUrl);
        assertEquals(1, results.size());
        GAV result = results.iterator().next();
        assertEquals("fixture", result.getGroupId());
        assertEquals(uri, result.getArtifactLink());
    }

    @Test
    public void emptyAndMalformedResponsesDoNotProduceCoordinates() throws IOException {
        for (String response : new String[] { "{\"results\":[]}", "invalid", "{}", null }) {
            ScriptedFinder finder = new ScriptedFinder(response);
            assertTrue(finder.search("fixture", "library", "1", null, null, false).isEmpty());
            assertEquals(BASE + "/api/search/gavc?g=fixture&a=library&v=1", finder.requestUrl);
        }
    }

    private static final class ScriptedFinder extends ArtifactorySourceCodeFinder {

        private final String response;
        private String requestUrl;

        private ScriptedFinder(String response) {
            super(BASE + "/webapp/home.html");
            this.response = response;
        }

        private Set<GAV> search(String group, String artifact, String version, String classifier, String checksum,
                boolean includeLink) throws IOException {
            return findArtifactsUsingArtifactory(group, artifact, version, classifier, checksum, includeLink);
        }

        @Override
        protected EcfHttpClient newHttpClient() {
            return new EcfHttpClient() {
                @Override
                public byte[] downloadToBytes(String url) throws IOException {
                    requestUrl = url;
                    if (response == null) {
                        throw new IOException("Simulated repository failure");
                    }
                    return response.getBytes(StandardCharsets.UTF_8);
                }
            };
        }
    }
}
