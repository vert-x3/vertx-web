/*
 * Copyright 2026 Red Hat, Inc.
 *
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * and Apache License v2.0 which accompanies this distribution.
 *
 * The Eclipse Public License is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *
 * The Apache License v2.0 is available at
 * http://www.opensource.org/licenses/apache2.0.php
 *
 * You may elect to redistribute this code under either of these licenses.
 */
package io.vertx.ext.web.tests.impl;

import io.vertx.ext.web.impl.Utils;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class HiddenPathSeparatorTest {

  @ParameterizedTest
  @ValueSource(strings = {
    // single encoded
    "/%2F", "/%2f", "/%5C", "/%5c",
    // double encoded
    "/%252F", "/%252f", "/%255C", "/%255c",
    // raw backslash
    "/\\", "\\",
    // position in the path
    "%2F", "/a%2Fb", "/a/b%2F", "/a/b%5C",
    // preceded by other percent signs
    "/%%2F", "/%2525%2F", "/%25%252F"
  })
  public void testHiddenSeparator(String path) {
    assertTrue(Utils.hasHiddenPathSeparator(path), path);
  }

  @ParameterizedTest
  @ValueSource(strings = {
    "", "/", "/a/b", "/a b", "/%20", "/%2E%2E/", "/%3B", "/%2E",
    // truncated escapes at the end of the path
    "/%", "/%2", "/%5", "/%25", "/%252", "/%255", "/a%",
    // encoded percent sign not followed by a separator
    "/%2525", "/%25", "/%2520", "/%25%2",
    // triple encoded, only decoded twice by the router and the handlers
    "/%25252F", "/%25255C"
  })
  public void testNoHiddenSeparator(String path) {
    assertFalse(Utils.hasHiddenPathSeparator(path), path);
  }
}
