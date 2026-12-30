// @below-java21-jdk-skip-test

import org.checkerframework.common.value.qual.IntVal;

// A case constant refines a boxed switch selector unless the guard of an earlier case might write
// the selector variable.
public class BoxedSwitchGuard {

  Integer field;

  // A guard cannot assign to a field directly, but it can call a method that does so.
  int writeField() {
    field = 2;
    return 2;
  }

  // The guard of a later case is evaluated only after the `case 1` label is tested, so it does not
  // prevent the refinement.
  void laterGuardWritesSelector() {
    switch (field) {
      case 1 -> {
        @IntVal(1) Integer one = field;
      }
      case Integer x when writeField() == 3 -> {}
      default -> {}
    }
  }
}
