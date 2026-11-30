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

package io.vertx.ext.web.templ.pebble;

import io.pebbletemplates.pebble.PebbleEngine;
import io.vertx.codegen.annotations.GenIgnore;
import io.vertx.codegen.annotations.VertxGen;
import io.vertx.core.Vertx;
import io.vertx.ext.web.common.template.TemplateEngine;
import io.vertx.ext.web.templ.pebble.impl.PebbleTemplateEngineImpl;

/**
 * A template engine that uses the Pebble library.
 * The {@link #unwrap()} shall return an object of class {@link PebbleEngine}
 *
 * @author Dan Kristensen
 */
@VertxGen
public interface PebbleTemplateEngine extends TemplateEngine {

  /**
   * Default template extension
   */
  String DEFAULT_TEMPLATE_EXTENSION = "peb";

  /**
   * Create a template engine using defaults
   *
   * @return the engine
   */
  static PebbleTemplateEngine create(Vertx vertx) {
    return new PebbleTemplateEngineImpl(vertx, DEFAULT_TEMPLATE_EXTENSION);
  }

  /**
   * Create a template engine using defaults
   *
   * @return the engine
   */
  static PebbleTemplateEngine create(Vertx vertx, String extension) {
    return new PebbleTemplateEngineImpl(vertx, extension);
  }

  /**
   * Create a template engine using a custom Builder, e.g. if
   * you want use custom Filters or Functions.
   * <p>
   * Pebble only allows method calls on a fixed set of JDK types unless the engine is
   * configured otherwise. A custom engine is used as-is, so it must allow the Vert.x
   * {@link io.vertx.core.json.JsonObject} and {@link io.vertx.core.json.JsonArray} methods if
   * templates access them:
   * <pre>{@code
   * PebbleEngine pebble = new PebbleEngine.Builder()
   *   .loader(new PebbleVertxLoader(vertx))
   *   .methodAccessValidator(AllowlistMethodAccessValidator.builder()
   *     .allowDefaults()
   *     .allowTypes(JsonObject.class, JsonArray.class)
   *     .allowPackages("com.acme.model") // allow your own model classes if needed
   *     .build())
   *   .build();
   * PebbleTemplateEngine engine = PebbleTemplateEngine.create(vertx, pebble);
   * }</pre>
   * Engines created by {@link #create(Vertx)} and {@link #create(Vertx, String)} already
   * configure such a validator.
   *
   * @return the engine
   */
  @GenIgnore(GenIgnore.PERMITTED_TYPE)
  static PebbleTemplateEngine create(Vertx vertx, PebbleEngine engine) {
    return create(vertx, DEFAULT_TEMPLATE_EXTENSION, engine);
  }

  /**
   * Create a template engine using a custom Builder, e.g. if
   * you want use custom Filters or Functions.
   * <p>
   * See {@link #create(Vertx, PebbleEngine)} for the method access validator a custom engine
   * must configure.
   *
   * @return the engine
   */
  @GenIgnore(GenIgnore.PERMITTED_TYPE)
  static PebbleTemplateEngine create(Vertx vertx, String extension, PebbleEngine engine) {
    return new PebbleTemplateEngineImpl(vertx, extension, engine);
  }

  @Override
  PebbleEngine unwrap();
}
