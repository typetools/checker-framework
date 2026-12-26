// @below-java21-jdk-skip-test

// Test that a guard does not discard the value of the switch temporary variable when the selector
// expression is a binary operation, whose value the store cannot hold.

import org.checkerframework.common.value.qual.StringVal;

public class SwitchGuardBinarySelector {

  boolean guard() {
    return false;
  }

  void binarySelector(@StringVal("a") String a) {
    switch (a + "b") {
      case String s when guard() -> {}
      case String last -> {
        @StringVal({"ab", "nullb"}) String x = last;
      }
    }
  }
}
