// @below-java21-jdk-skip-test

// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A record pattern invokes the accessor of each record component on the matched value, so the
// matched value must satisfy the accessor's receiver type, as for an explicit invocation, whether
// or not the nested pattern writes a type.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class AccessorReceiver {

  record UntaintedReceiver(String value) {
    @SuppressWarnings("tainting") // the field is @Tainted
    public @Untainted String value(@Untainted UntaintedReceiver this) {
      return value;
    }
  }

  void untainted(@Untainted UntaintedReceiver r) {
    @Untainted String fromAccessor = r.value();
    if (r instanceof UntaintedReceiver(var x)) {
      @Untainted String fromVar = x;
    }
    if (r instanceof UntaintedReceiver(String x)) {}
  }

  void tainted(@Tainted UntaintedReceiver r) {
    // :: error: [method.invocation]
    String fromAccessor = r.value();
    // :: error: [method.invocation]
    if (r instanceof UntaintedReceiver(var x)) {}
    // :: error: [method.invocation]
    if (r instanceof UntaintedReceiver(String x)) {}
  }

  void taintedSwitch(@Tainted Object o) {
    switch (o) {
      // :: error: [method.invocation]
      case UntaintedReceiver(var x) -> {}
      default -> {}
    }
  }

  record Outer(UntaintedReceiver inner) {}

  void nested(@Untainted Outer o) {
    // The component `inner` is @Tainted, so the nested record pattern's accessor receives a
    // @Tainted receiver.
    // :: error: [method.invocation]
    if (o instanceof Outer(UntaintedReceiver(var x))) {}
  }

  record GenericUntaintedReceiver<T>(T value) {
    @SuppressWarnings("tainting") // the field's type is not @Untainted
    public @Untainted T value(@Untainted GenericUntaintedReceiver<T> this) {
      return value;
    }
  }

  void genericUntainted(@Untainted GenericUntaintedReceiver<String> r) {
    if (r instanceof GenericUntaintedReceiver(var x)) {
      @Untainted String fromVar = x;
    }
  }

  void genericTainted(@Tainted GenericUntaintedReceiver<String> r) {
    // :: error: [method.invocation]
    if (r instanceof GenericUntaintedReceiver(var x)) {}
    // :: error: [method.invocation]
    if (r instanceof GenericUntaintedReceiver<String>(String x)) {}
  }
}
