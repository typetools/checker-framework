// @below-java21-jdk-skip-test

// Test that a switch whose selector expression has no value in the store, such as a string
// concatenation, does not crash the checker when an earlier case has a guard with side effects.

import org.checkerframework.common.value.qual.StringVal;

public class SwitchSelectorConcatenationGuard {

  boolean flag;

  String field = "";

  boolean clearFlag() {
    flag = false;
    return flag;
  }

  void concatenation(String prefix) {
    switch (prefix + "a") {
      case String s when clearFlag() -> {}
      case "ba" -> {}
      default -> {}
    }
  }

  // The guard cannot change `s`, so the case refines `s` even though it cannot refine the
  // concatenation.
  void assignedConcatenation(String prefix, String s) {
    switch (s = prefix + "a") {
      case String t when clearFlag() -> {}
      case "ba" -> {
        @StringVal("ba") String x = s;
        // :: error: (assignment)
        @StringVal("ba") String y = prefix;
      }
      default -> {}
    }
  }
}
