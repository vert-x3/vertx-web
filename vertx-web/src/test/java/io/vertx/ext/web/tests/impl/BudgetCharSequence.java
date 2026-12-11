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

/**
 * A char sequence that counts the characters read from it and fails when a budget is exceeded.
 * <p>
 * It is given to a {@link java.util.regex.Matcher} in place of the text to match: the regex engine reads the text one
 * character at a time, so the number of characters read measures the work of the engine. The tests use it to check
 * how the work grows with the length of the text, and the budget to stop a regular expression that backtracks.
 */
public final class BudgetCharSequence implements CharSequence {

  /**
   * Thrown by {@link #charAt(int)} when the budget is exceeded, it has no stack trace and must be compared by
   * identity.
   */
  public static final RuntimeException BUDGET_EXCEEDED = new RuntimeException("Budget exceeded", null, false, false) {
  };

  private final CharSequence text;
  private final long budget;
  private long count;

  /**
   * @param text the text to match
   * @param budget the maximum number of characters that can be read
   */
  public BudgetCharSequence(CharSequence text, long budget) {
    this.text = text;
    this.budget = budget;
  }

  /**
   * @return the number of characters read so far
   */
  public long count() {
    return count;
  }

  @Override
  public int length() {
    return text.length();
  }

  @Override
  public char charAt(int index) {
    if (++count > budget) {
      throw BUDGET_EXCEEDED;
    }
    return text.charAt(index);
  }

  @Override
  public CharSequence subSequence(int start, int end) {
    return text.subSequence(start, end);
  }

  @Override
  public String toString() {
    return text.toString();
  }
}
