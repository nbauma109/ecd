/*******************************************************************************
 * © 2024-2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.source.attach.finder;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class SonatypeSourceCodeFinderTest extends AbstractSourceCodeFinderTests {

    @Test
    public void testFind() throws IOException {
        testFindOSGIServiceEvent(null);
    }

    /** The searches of the finder are posted to Maven Central: here a local server answers instead. */
    @Test
    public void postedJsonIsAnsweredWithTheBodyOfTheResponse() throws Exception {
        byte[] body = "{\"components\":[]}".getBytes(StandardCharsets.UTF_8);
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(30_000);
            Thread responder = new Thread(() -> respond(server, body));
            responder.start();

            Method postJson = SonatypeSourceCodeFinder.class.getDeclaredMethod("postJson", String.class, String.class);
            postJson.setAccessible(true);
            Object response = postJson.invoke(new SonatypeSourceCodeFinder(),
                    "http://127.0.0.1:" + server.getLocalPort() + "/search", "{}");

            assertEquals("{\"components\":[]}", response);
            responder.join(30_000);
        }
    }

    private static void respond(ServerSocket server, byte[] body) {
        try (Socket socket = server.accept()) {
            socket.setSoTimeout(30_000);
            // read the whole request, headers then the two bytes of the payload, before answering
            InputStream input = socket.getInputStream();
            StringBuilder request = new StringBuilder();
            while (request.indexOf("\r\n\r\n{}") < 0) {
                int read = input.read();
                if (read < 0) {
                    return;
                }
                request.append((char) read);
            }
            OutputStream output = socket.getOutputStream();
            output.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + body.length
                    + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            output.write(body);
            output.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    protected AbstractSourceCodeFinder newSourceCodeFinder(String serviceUrl) {
        return new SonatypeSourceCodeFinder();
    }
}
