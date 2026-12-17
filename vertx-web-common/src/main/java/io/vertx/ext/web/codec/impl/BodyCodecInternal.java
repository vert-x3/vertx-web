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
package io.vertx.ext.web.codec.impl;

import io.vertx.core.Future;
import io.vertx.core.internal.http.ContentDecoder;
import io.vertx.ext.web.codec.BodyCodec;
import io.vertx.ext.web.codec.spi.BodyStream;

/**
 * Internal body codec contract decoding the content without intermediary copies.
 *
 * @author <a href="mailto:julien@julienviet.com">Julien Viet</a>
 */
public interface BodyCodecInternal<T> extends BodyCodec<T> {

  /**
   * Create a content decoder.
   * <p>
   * The decoded result is signalled by the future returned by {@link ContentDecoder#handleEnd()}, the future
   * can be completed after the end of the content, e.g. a codec piping the content to a stream completes
   * the result after the stream is ended.
   *
   * @return the content decoder
   */
  ContentDecoder<Future<T>> decoder() throws Exception;

  @Override
  default BodyStream<T> stream() throws Exception {
    throw new UnsupportedOperationException();
  }
}
