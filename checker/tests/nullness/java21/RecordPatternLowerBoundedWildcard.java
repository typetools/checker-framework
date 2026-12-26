// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Inference does not crash when the matched type has a lower-bounded wildcard whose bound is a type
// variable.

public class RecordPatternLowerBoundedWildcard {

  record Box<T>(T value) {}

  <U> void varPattern(Box<? super U> b) {
    if (b instanceof Box(var x)) {}
  }

  <U> void explicitPattern(Box<? super U> b) {
    if (b instanceof Box(Object x)) {}
  }

  <U> void caseLabel(Box<? super U> b) {
    switch (b) {
      case Box(var x) -> {}
    }
  }
}
