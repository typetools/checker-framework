// @below-java21-jdk-skip-test

// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A record pattern invokes the accessor of each record component, so the accessor's preconditions
// must hold, as for an explicit invocation.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.RequiresNonNull;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.TerminatesExecution;

public class RecordPatternAccessorPrecondition {

  static @Nullable String state;

  record R(String value) {
    @Override
    @RequiresNonNull("RecordPatternAccessorPrecondition.state")
    public String value() {
      return state;
    }
  }

  void notEstablished(Object o, R r) {
    // :: error: [contracts.precondition]
    r.value();
    // :: error: [contracts.precondition]
    if (o instanceof R(var v)) {
      v.toString();
    }
  }

  void established(Object o, R r) {
    if (state != null) {
      r.value();
    }
    // Test `state` again, because `value()` is not pure, so invoking it discards the refinement of
    // `state`.
    if (state != null) {
      if (o instanceof R(var v)) {
        v.toString();
      }
    }
  }

  record ClearingFirst(int reset, String value) {
    @Override
    public int reset() {
      state = null;
      return reset;
    }

    @Override
    @RequiresNonNull("RecordPatternAccessorPrecondition.state")
    public String value() {
      return state;
    }
  }

  // The record pattern invokes `reset()`, which is not side-effect-free, before `value()`.
  void invalidatedByEarlierAccessor(Object o, ClearingFirst c) {
    if (state != null) {
      c.reset();
      // :: error: [contracts.precondition]
      c.value();
    }
    if (state != null) {
      // :: error: [contracts.precondition]
      if (o instanceof ClearingFirst(var a, var b)) {}
    }
  }

  static final @Nullable String finalState = System.getProperty("my.property");

  record ClearingFirstFinal(int reset, String value) {
    @Override
    public int reset() {
      state = null;
      return reset;
    }

    @Override
    @RequiresNonNull("RecordPatternAccessorPrecondition.finalState")
    public String value() {
      return finalState;
    }
  }

  // `reset()` is not side-effect-free, but it cannot reassign the final field `finalState`.
  void finalFieldNotInvalidatedByEarlierAccessor(Object o, ClearingFirstFinal c) {
    if (finalState != null) {
      c.reset();
      c.value();
      if (o instanceof ClearingFirstFinal(var a, var b)) {}
    }
    // :: error: [contracts.precondition]
    if (o instanceof ClearingFirstFinal(var a, var b)) {}
  }

  record ClearingLast(String value, int reset) {
    @Override
    @SideEffectFree
    @RequiresNonNull("RecordPatternAccessorPrecondition.state")
    public String value() {
      return state;
    }

    @Override
    public int reset() {
      state = null;
      return reset;
    }
  }

  // The record pattern invokes `value()` before `reset()`.
  void notInvalidatedByLaterAccessor(Object o) {
    if (state != null) {
      if (o instanceof ClearingLast(var a, var b)) {}
    }
  }

  record ClearingOuter(R inner) {
    @Override
    public R inner() {
      state = null;
      return inner;
    }
  }

  record PlainOuter(R inner) {}

  record ClearingSibling(R first, int reset) {
    @Override
    public int reset() {
      state = null;
      return reset;
    }
  }

  record PlainPair(Object first, R second) {}

  record Clearing(int reset) {
    @Override
    public int reset() {
      state = null;
      return reset;
    }
  }

  void nested(Object o) {
    if (state != null) {
      // :: error: [contracts.precondition]
      if (o instanceof ClearingOuter(R(var v))) {}
    }
    if (state != null) {
      // The accessor `inner()` is generated, so it is side-effect-free.
      if (o instanceof PlainOuter(R(var v))) {}
    }
    if (state != null) {
      // The record pattern might invoke `reset()` before it matches the nested record pattern.
      // :: error: [contracts.precondition]
      if (o instanceof ClearingSibling(R(var v), var r)) {}
    }
    if (state != null) {
      // :: error: [contracts.precondition]
      if (o instanceof PlainPair(Clearing(var c), R(var v))) {}
    }
    if (state != null) {
      if (o instanceof PlainPair(var c, R(var v))) {}
    }
  }

  // A record pattern that invokes `reset()` discards the refinement of `state`.
  void invalidatedByEarlierMatch(Object o) {
    if (state != null) {
      if (o instanceof PlainPair(var a, var b)) {}
      state.toString();
    }
    if (state != null) {
      if (o instanceof Clearing(var c)) {}
      // :: error: [dereference.of.nullable]
      state.toString();
    }
    if (state != null) {
      if (o instanceof PlainPair(Clearing(var c), var b)) {}
      // :: error: [contracts.precondition]
      if (o instanceof R(var v)) {}
    }
  }

  @TerminatesExecution
  static void stop() {
    throw new Error();
  }

  // Unreachable code is not checked, as for an explicit invocation.
  void unreachable(Object o, R r) {
    stop();
    r.value();
    if (o instanceof R(var v)) {}
  }

  void unreachableSwitch(Object o) {
    stop();
    switch (o) {
      case R(var v) -> {}
      default -> {}
    }
  }

  record RequiresThis(String value) {
    @Override
    @Pure
    @RequiresNonNull("this")
    public String value() {
      return value;
    }
  }

  record NullableComponent(@Nullable RequiresThis inner) {}

  // A record pattern does not match null, so the receiver of the accessor is non-null even if the
  // matched expression is nullable.
  void matchedReceiver(@Nullable RequiresThis r, @Nullable Object o) {
    if (r instanceof RequiresThis(var v)) {}
    if (o instanceof RequiresThis(var v)) {}
    if (o instanceof NullableComponent(RequiresThis(var v))) {}
    switch (r) {
      case null -> {}
      case RequiresThis(var v) -> {}
    }
  }

  record RequiresParenthesizedThis(String value) {
    @Override
    @Pure
    @RequiresNonNull("(this)")
    public String value() {
      return value;
    }
  }

  void matchedReceiverParenthesized(@Nullable RequiresParenthesizedThis r) {
    if (r instanceof RequiresParenthesizedThis(var v)) {
      r.value();
    }
  }

  record RequiresThisAfterSideEffect(int reset, String value) {
    @Override
    public int reset() {
      state = null;
      return reset;
    }

    @Override
    @RequiresNonNull("this")
    public String value() {
      return value;
    }
  }

  static @Nullable RequiresThisAfterSideEffect field;

  // The side effects of `reset()` cannot make the matched value null.
  void matchedReceiverAfterSideEffect(@Nullable RequiresThisAfterSideEffect r) {
    if (r instanceof RequiresThisAfterSideEffect(var a, var b)) {}
    if (field instanceof RequiresThisAfterSideEffect(var a, var b)) {}
  }
}
