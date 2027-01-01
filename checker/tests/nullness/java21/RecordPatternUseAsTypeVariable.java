// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A nested binding variable whose type is a type variable `T` has type `T`, like a local variable
// that is initialized by a call to the record component's accessor.

import org.checkerframework.checker.nullness.qual.Nullable;

public class RecordPatternUseAsTypeVariable {

  record Box<T extends @Nullable Object>(T value) {}

  <T extends @Nullable Object> T accessor(Box<T> b) {
    T t = b.value();
    return t;
  }

  <T extends @Nullable Object> T explicitInstanceOf(Box<T> b) {
    if (b instanceof Box<T>(T t)) {
      return t;
    }
    throw new Error();
  }

  <T extends @Nullable Object> T varInstanceOf(Box<T> b) {
    if (b instanceof Box<T>(var t)) {
      return t;
    }
    throw new Error();
  }

  <T extends @Nullable Object> T explicitCaseLabel(Box<T> b) {
    return switch (b) {
      case Box<T>(T t) -> t;
    };
  }

  <T extends @Nullable Object> T varCaseLabel(Box<T> b) {
    return switch (b) {
      case Box<T>(var t) -> t;
    };
  }

  <T extends @Nullable Object> Box<T> argument(Box<T> b) {
    if (b instanceof Box<T>(T t)) {
      return new Box<T>(t);
    }
    throw new Error();
  }
}
