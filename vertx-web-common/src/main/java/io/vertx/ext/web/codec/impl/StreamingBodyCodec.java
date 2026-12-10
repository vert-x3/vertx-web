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
import io.vertx.core.VertxException;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.internal.buffer.BufferInternal;
import io.vertx.core.internal.http.ContentDecoder;
import io.vertx.core.internal.http.FlowController;
import io.vertx.core.streams.WriteStream;

/**
 * @author <a href="mailto:julien@julienviet.com">Julien Viet</a>
 */
public class StreamingBodyCodec implements BodyCodecInternal<Void> {

  private final WriteStream<Buffer> stream;
  private final boolean close;
  private Throwable error;

  public StreamingBodyCodec(WriteStream<Buffer> stream) {
    this(stream, true);
  }

  public StreamingBodyCodec(WriteStream<Buffer> stream, boolean close) {
    this.stream = stream;
    this.close = close;
  }

  public void init() {
    stream.exceptionHandler(err -> {
      synchronized (StreamingBodyCodec.this) {
        error = err;
      }
    });
  }

  @Override
  public ContentDecoder<Future<Void>> decoder() throws Exception {
    synchronized (this) {
      if (error != null) {
        if (error instanceof Exception) {
          throw ((Exception) error);
        } else {
          throw new VertxException(error);
        }
      }
    }
    return new ContentDecoder<>() {

      private FlowController flowController;
      private Throwable failure;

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
      public Future<Void> handleEnd() {
        Throwable err = failure;
        if (err == null) {
          synchronized (StreamingBodyCodec.this) {
            err = error;
          }
        }
        if (err != null) {
          return Future.failedFuture(err);
        }
        if (close) {
          return stream.end();
        } else {
          return Future.succeededFuture();
        }
      }

      @Override
      public void handleClose(Throwable cause) {
      }
    };
  }
}
