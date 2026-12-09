/*
 * Copyright 2014 Red Hat, Inc.
 *
 *  All rights reserved. This program and the accompanying materials
 *  are made available under the terms of the Eclipse Public License v1.0
 *  and Apache License v2.0 which accompanies this distribution.
 *
 *  The Eclipse Public License is available at
 *  http://www.eclipse.org/legal/epl-v10.html
 *
 *  The Apache License v2.0 is available at
 *  http://www.opensource.org/licenses/apache2.0.php
 *
 *  You may elect to redistribute this code under either of these licenses.
 */

package io.vertx.ext.web;

import io.vertx.core.net.impl.URIDecoder;
import io.vertx.ext.web.impl.Utils;
import org.junit.Test;

import java.time.Instant;

import static org.junit.Assert.assertEquals;

/**
 * @author <a href="http://tfox.org">Tim Fox</a>
 * @author <a href="mailto:plopes@redhat.com">Paulo Lopes</a>
 */
public class UtilsTest {

  @Test
  public void testFormatHttpDate() {
    // HTTP-date (IMF-fixdate, RFC 9110 section 5.6.7) always uses a 2-digit day, even for days 1 to 9
    assertEquals("Sun, 06 Nov 1994 08:49:37 GMT",
            Utils.formatHttpDate(Instant.parse("1994-11-06T08:49:37Z").toEpochMilli()));
    assertEquals("Thu, 03 Dec 2026 06:18:41 GMT",
            Utils.formatHttpDate(Instant.parse("2026-12-03T06:18:41Z").toEpochMilli()));
    assertEquals("Sun, 13 Dec 2026 06:18:41 GMT",
            Utils.formatHttpDate(Instant.parse("2026-12-13T06:18:41Z").toEpochMilli()));
  }

  @Test
  public void testParseRFC1123DateTimeDayWidths() {
    // Parsing stays lenient: dates with a single-digit day are still accepted, as well as
    // the strict 2-digit IMF-fixdate dates now generated for header fields
    long expected = Instant.parse("2026-12-03T06:18:41Z").toEpochMilli();
    assertEquals(expected, Utils.parseRFC1123DateTime("Thu, 3 Dec 2026 06:18:41 GMT"));
    assertEquals(expected, Utils.parseRFC1123DateTime("Thu, 03 Dec 2026 06:18:41 GMT"));
  }

  @Test
  public void testSockJSEscape() throws Exception {
    assertEquals("[\"x\"]", URIDecoder.decodeURIComponent("%5B%22x%22%5D", true));
    assertEquals("[\"abc\"]", URIDecoder.decodeURIComponent("%5B%22abc%22%5D", true));
    assertEquals("[\"x", URIDecoder.decodeURIComponent("%5B%22x", true));
    assertEquals("[\"b\"]", URIDecoder.decodeURIComponent("%5B%22b%22%5D", true));
  }
}
