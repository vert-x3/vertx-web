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
package io.vertx.ext.web;

import io.vertx.codegen.annotations.VertxGen;

/**
 * The engine a router uses to match the path of a request with the routes that declare parameters.
 * <p>
 * It does not apply to the regular expressions you provide, e.g. with {@link Router#routeWithRegex(String)}: they
 * are used as provided, nor to the virtual hosts, see {@link Route#virtualHost(String, boolean)}.
 *
 * @see Router#pathMatching(MatchingEngine)
 */
@VertxGen
public enum MatchingEngine {

  /**
   * Paths are matched with regular expressions in a time proportional to the length of the request, this is the
   * default.
   */
  REGEX_LINEAR,

  /**
   * Paths are matched with the regular expressions of the versions without {@link #REGEX_LINEAR}. Rejecting a request can take a time which is
   * polynomial in its length when a path segment declares several parameters, e.g. {@code /:name.:ext}.
   * <p>
   * A route matches the same requests and captures the same values as with {@link #REGEX_LINEAR}, except that:
   * <ul>
   *   <li>in a path that declares parameters, the regular expression operators other than {@code ( ) $ + .} are
   *   interpreted. With {@link #REGEX_LINEAR} they are literals.</li>
   *   <li>an {@code integer} and a {@code number} parameter have any number of digits and can start with zeros.
   *   With {@link #REGEX_LINEAR} they have at most 19 digits, and as many after the dot, without leading zero:
   *   {@code /007} is not an integer.</li>
   *   <li>the paths that {@link #REGEX_LINEAR} rejects with an {@link IllegalArgumentException} are accepted: an integer
   *   or a number directly followed by another parameter, e.g. {@code /:x::integer:y::integer}, and a number
   *   followed by a dot and a digit, or by a dot and a typed parameter, between two untyped parameters of a
   *   segment.</li>
   *   <li>what a trailing {@code *} captures cannot contain a line terminator.</li>
   * </ul>
   *
   * @deprecated this engine is kept for backward compatibility and will be removed in Vert.x 6
   */
  @Deprecated
  REGEX_LEGACY
}
