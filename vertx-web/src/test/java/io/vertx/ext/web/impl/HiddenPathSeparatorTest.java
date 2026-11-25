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
package io.vertx.ext.web.impl;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

@RunWith(Parameterized.class)
public class HiddenPathSeparatorTest {

  private static final String[] HIDDEN = {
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
  };

  private static final String[] NOT_HIDDEN = {
    "", "/", "/a/b", "/a b", "/%20", "/%2E%2E/", "/%3B", "/%2E",
    // truncated escapes at the end of the path
    "/%", "/%2", "/%5", "/%25", "/%252", "/%255", "/a%",
    // encoded percent sign not followed by a separator
    "/%2525", "/%25", "/%2520", "/%25%2",
    // triple encoded, only decoded twice by the router and the handlers
    "/%25252F", "/%25255C"
  };

  @Parameterized.Parameters(name = "{0} -> {1}")
  public static Iterable<Object[]> data() {
    List<Object[]> data = new ArrayList<>();
    for (String path : HIDDEN) {
      data.add(new Object[]{path, true});
    }
    for (String path : NOT_HIDDEN) {
      data.add(new Object[]{path, false});
    }
    return data;
  }

  private final String path;
  private final boolean hidden;

  public HiddenPathSeparatorTest(String path, boolean hidden) {
    this.path = path;
    this.hidden = hidden;
  }

  @Test
  public void testHasHiddenPathSeparator() {
    assertEquals(path, hidden, Utils.hasHiddenPathSeparator(path));
  }
}
