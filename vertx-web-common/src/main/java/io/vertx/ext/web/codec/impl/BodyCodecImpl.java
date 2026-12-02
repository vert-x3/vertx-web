/*
 * Copyright (c) 2011-2013 The original author or authors
 * ------------------------------------------------------
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * and Apache License v2.0 which accompanies this distribution.
 *
 *     The Eclipse Public License is available at
 *     http://www.eclipse.org/legal/epl-v10.html
 *
 *     The Apache License v2.0 is available at
 *     http://www.opensource.org/licenses/apache2.0.php
 *
 * You may elect to redistribute this code under either of these licenses.
 */
package io.vertx.ext.web.codec.impl;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.CompositeByteBuf;
import io.netty.buffer.Unpooled;
import io.vertx.core.Future;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.internal.buffer.BufferInternal;
import io.vertx.core.internal.http.ContentDecoder;
import io.vertx.core.internal.http.FlowController;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.Json;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.codec.BodyCodec;

import java.util.function.Function;

/**
 * @author <a href="mailto:julien@julienviet.com">Julien Viet</a>
 */
public class BodyCodecImpl<T> implements BodyCodecInternal<T> {

  public static final Function<Buffer, Void> VOID_DECODER = buff -> null;
  public static final Function<Buffer, String> UTF8_DECODER = Buffer::toString;
  public static final Function<Buffer, JsonObject> JSON_OBJECT_DECODER = buff -> {
    Object val = Json.decodeValue(buff);
    if (val == null) {
      return null;
    }
    if (val instanceof JsonObject) {
      return (JsonObject) val;
    }
    throw new DecodeException("Invalid Json Object decoded as " + val.getClass().getName());
  };
  public static final Function<Buffer, JsonArray> JSON_ARRAY_DECODER = buff -> {
    Object val = Json.decodeValue(buff);
    if (val == null) {
      return null;
    }
    if (val instanceof JsonArray) {
      return (JsonArray) val;
    }
    throw new DecodeException("Invalid Json Object decoded as " + val.getClass().getName());
  };
  public static final BodyCodec<String> STRING = new BodyCodecImpl<>(UTF8_DECODER, true);
  public static final BodyCodec<Void> NONE = new BodyCodecImpl<>(VOID_DECODER, true);
  public static final BodyCodec<Buffer> BUFFER = new BodyCodecImpl<>(Function.identity(), false);
  public static final BodyCodec<JsonObject> JSON_OBJECT = new BodyCodecImpl<>(JSON_OBJECT_DECODER, true);
  public static final BodyCodec<JsonArray> JSON_ARRAY = new BodyCodecImpl<>(JSON_ARRAY_DECODER, true);

  public static BodyCodecImpl<String> string(String encoding) {
    return new BodyCodecImpl<>(buff -> buff.toString(encoding), true);
  }

  public static <T> BodyCodec<T> json(Class<T> type) {
    return new BodyCodecImpl<>(jsonDecoder(type), true);
  }

  public static <T> Function<Buffer, T> jsonDecoder(Class<T> type) {
    return buff -> Json.decodeValue(buff, type);
  }

  private final Function<Buffer, T> decoder;
  private final boolean directDecode;

  public BodyCodecImpl(Function<Buffer, T> decoder) {
    // The decode function might retain the buffer it is given, e.g. Function.identity(), the content
    // must then be decoded from a buffer the result can own
    this(decoder, false);
  }

  private BodyCodecImpl(Function<Buffer, T> decoder, boolean directDecode) {
    this.decoder = decoder;
    this.directDecode = directDecode;
  }

  @Override
  public ContentDecoder<Future<T>> decoder() {
    if (decoder == VOID_DECODER) {
      return new ContentDecoder<>() {
        @Override
        public void init(FlowController flowController) {
        }
        @Override
        public void handle(ByteBuf chunk) {
        }
        @Override
        public Future<T> handleEnd() {
          return Future.succeededFuture();
        }
        @Override
        public void handleClose(Throwable cause) {
        }
      };
    }
    return new ContentDecoder<>() {

      private ByteBuf body;
      private boolean composed;
      private boolean closed;

      @Override
      public void init(FlowController flowController) {
      }

      @Override
      public void handle(ByteBuf chunk) {
        if (closed) {
          return;
        }
        if (body == null) {
          // The content often fits in a single chunk, the composite buffer is only allocated
          // when more content is signalled
          body = chunk.retain();
        } else {
          CompositeByteBuf composite;
          if (composed) {
            composite = (CompositeByteBuf) body;
          } else {
            composite = Unpooled.compositeBuffer(Integer.MAX_VALUE);
            composite.addComponent(true, body);
            body = composite;
            composed = true;
          }
          composite.addComponent(true, chunk.retain());
        }
      }

      @Override
      public Future<T> handleEnd() {
        ByteBuf bb = body;
        if (bb == null) {
          return Future.succeededFuture();
        }
        try {
          if (!bb.isReadable()) {
            return Future.succeededFuture();
          }
          Buffer buff = directDecode ? BufferInternal.buffer(bb) : BufferInternal.buffer(bb.copy());
          return Future.succeededFuture(decoder.apply(buff));
        } finally {
          release();
        }
      }

      @Override
      public void handleClose(Throwable cause) {
        closed = true;
        release();
      }

      private void release() {
        ByteBuf bb = body;
        body = null;
        if (bb != null) {
          bb.release();
        }
      }
    };
  }
}
