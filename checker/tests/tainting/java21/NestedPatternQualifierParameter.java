// @below-java21-jdk-skip-test

// The qualifier of a binding variable of a nested type pattern whose type has a qualifier parameter
// must be the same as the qualifier of the record component, as for a type pattern in instanceof.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.HasQualifierParameter;

public class NestedPatternQualifierParameter {
  @HasQualifierParameter(Tainted.class)
  static class Buffer {}

  @HasQualifierParameter(Tainted.class)
  static class MyBuffer extends Buffer {}

  record UntaintedHolder(@Untainted Buffer value) {}

  record TaintedHolder(@Tainted Buffer value) {}

  void untaintedComponent(Object o) {
    // :: warning: [nested.pattern.unsafe]
    if (o instanceof UntaintedHolder(@Tainted MyBuffer b)) {}
    if (o instanceof UntaintedHolder(@Untainted MyBuffer b)) {}
  }

  void taintedComponent(Object o) {
    if (o instanceof TaintedHolder(@Tainted MyBuffer b)) {}
    // :: warning: [nested.pattern.unsafe]
    if (o instanceof TaintedHolder(@Untainted MyBuffer b)) {}
  }
}
