// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// The type of a `var` binding variable is the binding variable's Java type, even if the type of the
// record component is a type variable or an array of a type variable.

import java.util.List;

public class RecordPatternVarTypeVariableComponent {

  record Box<T>(T t) {}

  <V extends List<Integer>> void typeVariable(Box<V> b, List<Double> other) {
    if (b instanceof Box<? extends List<? extends Number>>(var x)) {
      // The Java type of `x` is List<? extends Number>.
      x = other;
    }
  }

  <V extends CharSequence> void arrayOfTypeVariable(Box<V[]> b) {
    if (b instanceof Box<? extends CharSequence[]>(var x)) {
      // The Java type of `x` is CharSequence[].
      x = new String[0];
    }
  }
}
