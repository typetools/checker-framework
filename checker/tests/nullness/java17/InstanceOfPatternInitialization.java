// @below-java17-jdk-skip-test

import org.checkerframework.checker.initialization.qual.Initialized;
import org.checkerframework.checker.initialization.qual.UnderInitialization;
import org.checkerframework.checker.initialization.qual.UnknownInitialization;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class InstanceOfPatternInitialization {

  // A type pattern in an instanceof does not match null, so the binding variable is non-null.
  void nullable(@Nullable Object o) {
    if (o instanceof String s) {
      s.length();
    }
  }

  // An explicitly @NonNull binding variable is safe even when the expression is @Nullable.
  void nonNullExplicit(@Nullable Object o) {
    if (o instanceof @NonNull String s) {
      s.length();
    }
  }

  // Likewise for an explicitly @NonNull reference type without a pattern.
  void nonNullExplicitNoPattern(@Nullable Object o) {
    // :: warning: [instanceof.nonnull.redundant]
    if (o instanceof @NonNull String) {}
  }

  // An unannotated binding variable has the qualifiers of the expression that instanceof tests.
  void unknownInitialization(@UnknownInitialization Object o) {
    if (o instanceof String s) {
      @UnknownInitialization String t = s;
      // :: error: [assignment]
      @Initialized String u = s;
    }
  }

  // instanceof does not check initialization, so writing @Initialized on the binding variable is
  // unsafe.
  void initializedExplicit(@UnknownInitialization Object o) {
    // :: warning: [instanceof.pattern.unsafe]
    if (o instanceof @Initialized String s) {
      @Initialized String t = s;
    }
  }

  // Likewise for an @Initialized reference type without a pattern.
  void initializedExplicitNoPattern(@UnknownInitialization Object o) {
    // :: warning: [instanceof.unsafe]
    if (o instanceof @Initialized String) {}
  }

  static class Sub extends InstanceOfPatternInitialization {}

  InstanceOfPatternInitialization() {
    if (this instanceof Sub s) {
      @UnderInitialization Sub t = s;
      // :: error: [method.invocation]
      s.hashCode();
    }
  }
}
