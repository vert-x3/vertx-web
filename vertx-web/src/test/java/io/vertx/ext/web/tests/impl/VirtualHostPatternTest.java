/*
 * Copyright 2026 Red Hat, Inc.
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
package io.vertx.ext.web.tests.impl;

import io.vertx.ext.web.Router;
import io.vertx.ext.web.impl.RouteImpl;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The regex of the hostname pattern of a route: it matches the same hosts as without the linear matching, where
 * each wildcard is {@code .*}.
 */
public class VirtualHostPatternTest {

  private static final boolean LINEAR = true;
  private static final boolean LEGACY = false;

  private static Pattern pattern(boolean linear, String hostnamePattern) {
    return ((RouteImpl) Router.router(null).route().virtualHost(hostnamePattern, linear)).state().getVirtualHostPattern();
  }

  private void assertMatches(String hostnamePattern, String host, boolean expected) {
    assertEquals(expected, pattern(LINEAR, hostnamePattern).matcher(host).matches(), hostnamePattern + " with " + host);
    assertEquals(expected, pattern(LEGACY, hostnamePattern).matcher(host).matches(), hostnamePattern + " with " + host);
  }

  @Test
  public void testMatches() {
    assertMatches("example.com", "example.com", true);
    assertMatches("example.com", "EXAMPLE.com", true);
    assertMatches("example.com", "examplexcom", false);
    assertMatches("example.com", "www.example.com", false);
    assertMatches("*.example.com", "www.example.com", true);
    assertMatches("*.example.com", "a.b.example.com", true);
    assertMatches("*.example.com", ".example.com", true);
    assertMatches("*.example.com", "example.com", false);
    assertMatches("*.example.com", "www.example.com.org", false);
    assertMatches("www.*", "www.example.com", true);
    assertMatches("www.*", "www.", true);
    assertMatches("www.*", "wwww.example.com", false);
    assertMatches("*", "example.com", true);
    assertMatches("*", "", true);
    assertMatches("*.*.example.com", "a.b.example.com", true);
    assertMatches("*.*.example.com", "a.b.c.example.com", true);
    assertMatches("*.*.example.com", "..example.com", true);
    assertMatches("*.*.example.com", "b.example.com", false);
    assertMatches("*.*.example.com", ".example.com", false);
    assertMatches("api.*.example.*", "api.eu.example.org", true);
    assertMatches("api.*.example.*", "api.example.org", false);
    assertMatches("*.a.*.a", "x.a.a", false);
    assertMatches("*.a.*.a", "x.a.y.a", true);
    assertMatches("*.a.*.a", "x.a.a.a", true);
    assertMatches("**.example.com", "www.example.com", true);
  }

  /**
   * Without the linear matching, each wildcard is {@code .*} and only the dots are escaped.
   */
  @Test
  public void testLegacy() {
    assertEquals("example\\.com", pattern(LEGACY, "example.com").pattern());
    assertEquals("(.*?)\\.(.*?)\\.example\\.com", pattern(LEGACY, "*.*.example.com").pattern());
    assertEquals("www[12]\\.(.*?)", pattern(LEGACY, "www[12].*").pattern());
    assertNotEquals("(.*?)\\.(.*?)\\.example\\.com", pattern(LINEAR, "*.*.example.com").pattern());
  }

  /**
   * The regex chars of a hostname pattern are literals, unless the linear matching is disabled.
   */
  @Test
  public void testRegexChars() {
    assertTrue(pattern(LINEAR, "www[12].example.com").matcher("www[12].example.com").matches());
    assertFalse(pattern(LINEAR, "www[12].example.com").matcher("www1.example.com").matches());
    assertTrue(pattern(LEGACY, "www[12].example.com").matcher("www1.example.com").matches());
    assertFalse(pattern(LEGACY, "www[12].example.com").matcher("www[12].example.com").matches());
    for (char c : "\\[]{}()?|^$+-".toCharArray()) {
      String hostnamePattern = "*" + c + "*" + c + "a";
      assertTrue(pattern(LINEAR, hostnamePattern).matcher("x" + c + "y" + c + "a").matches(), hostnamePattern);
      assertFalse(pattern(LINEAR, hostnamePattern).matcher("x" + c + "ya").matches(), hostnamePattern);
    }
  }

  private static final char[] ALPHABET = {'a', '.', 'b', 'A'};

  /**
   * Random hostname patterns, each with all the hosts up to a given length.
   */
  @Test
  public void testAllHosts() {
    Random random = new Random(473);
    String[] pieces = {"a", "a", "b", ".", ".", "*", "*", "*", "ab", "a.", ".a", "aa", ".."};
    int maxLength = 8;
    char[] chars = new char[maxLength];
    for (int i = 0; i < 600; i++) {
      StringBuilder sb = new StringBuilder();
      int count = 1 + random.nextInt(7);
      for (int j = 0; j < count; j++) {
        sb.append(pieces[random.nextInt(pieces.length)]);
      }
      String hostnamePattern = sb.toString();
      Pattern pattern = pattern(LINEAR, hostnamePattern);
      Pattern legacyPattern = pattern(LEGACY, hostnamePattern);
      for (int length = 0; length <= maxLength; length++) {
        int[] indexes = new int[length];
        while (true) {
          for (int j = 0; j < length; j++) {
            chars[j] = ALPHABET[indexes[j]];
          }
          String host = new String(chars, 0, length);
          if (legacyPattern.matcher(host).matches() != pattern.matcher(host).matches()) {
            fail(hostnamePattern + " (" + pattern + ") with " + host + ": expected matches=" + legacyPattern.matcher(host).matches());
          }
          int j = length - 1;
          while (j >= 0 && ++indexes[j] == ALPHABET.length) {
            indexes[j--] = 0;
          }
          if (j < 0) {
            break;
          }
        }
      }
    }
  }
}
