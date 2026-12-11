// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test

// Dataflow analysis terminates for an exhaustive switch whose only case refines a binding variable,
// inside an infinite loop.

public class ExhaustiveSwitchInLoop {

  void loop(Object o) {
    for (; ; ) {
      switch (o) {
        case Object obj -> {}
      }
    }
  }
}
