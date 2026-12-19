// @below-java21-jdk-skip-test

// Test that the Aliasing Checker does not crash on a `var` binding variable whose Java type is a
// declared type and whose record component's type is a type variable.

import java.util.List;

public class RecordPatternVarTypeVariableComponent {

  record Box<T>(T t) {}

  <V extends List<Integer>> void typeVariable(Box<V> b) {
    if (b instanceof Box<? extends List<? extends Number>>(var x)) {
      x.size();
    }
  }
}
