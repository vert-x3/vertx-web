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

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.vertx.core.Future;
import io.vertx.core.internal.buffer.BufferInternal;
import io.vertx.core.internal.http.ContentDecoder;
import io.vertx.core.internal.http.FlowController;
import io.vertx.ext.web.codec.spi.BodyStream;

/**
 * Adapts a {@link BodyStream} based codec to the {@link ContentDecoder} contract, preserving the
 * behavior of the previous pipe based implementation: one copy per chunk, back-pressure driven by the
 * stream write queue and the result obtained from the stream end and result futures.
 *
 * @author <a href="mailto:julien@julienviet.com">Julien Viet</a>
 */
public class BodyStreamDecoder<T> implements ContentDecoder<Future<T>> {

  private final BodyStream<T> stream;
  private FlowController flowController;
  private Throwable failure;

  public BodyStreamDecoder(BodyStream<T> stream) {
    this.stream = stream;
  }

  @Override
  public void init(FlowController flowController) {
    this.flowController = flowController;
    stream.drainHandler(v -> flowController.resume());
  }

  @Override
  public void handle(ByteBuf chunk) {
    if (failure != null) {
      return;
    }
    ByteBuf copy = Unpooled.buffer(chunk.readableBytes());
    copy.writeBytes(chunk, chunk.readerIndex(), chunk.readableBytes());
    stream.write(BufferInternal.buffer(copy)).onFailure(err -> {
      if (failure == null) {
        failure = err;
        flowController.resume();
      }
    });
    if (failure == null && stream.writeQueueFull()) {
      flowController.pause();
    }
  }

  @Override
  public Future<T> handleEnd() {
    if (failure != null) {
      return Future.failedFuture(failure);
    }
    return stream.end().compose(v -> stream.result());
  }

  @Override
  public void handleClose(Throwable cause) {
    if (cause != null) {
      stream.handle(cause);
    }
  }
}
