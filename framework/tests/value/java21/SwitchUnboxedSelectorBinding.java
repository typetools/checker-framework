// @below-java21-jdk-skip-test

// The CFG unboxes a switch selector of type Integer if the switch has no `case null` label.  The
// binding variable of a type pattern holds the original Integer reference, but the earlier cases
// that did not match still narrow its value.

import org.checkerframework.common.value.qual.IntVal;

public class SwitchUnboxedSelectorBinding {

  void lastCase(@IntVal({1, 2}) Integer i) {
    switch (i) {
      case 1 -> {}
      case Integer last -> {
        @IntVal(2) Integer two = last;
      }
    }
  }

  void noNarrowing(@IntVal({1, 2, 3}) Integer i) {
    switch (i) {
      case 1 -> {}
      case Integer last -> {
        @IntVal({2, 3}) Integer twoOrThree = last;
        // :: error: (assignment)
        @IntVal(2) Integer two = last;
      }
    }
  }
}
