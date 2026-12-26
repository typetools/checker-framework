// @below-java21-jdk-skip-test

import org.checkerframework.common.value.qual.IntVal;

// A case constant refines a boxed switch selector unless the guard of an earlier case might write
// the selector variable.
public class BoxedSwitchGuard {

  Integer field;

  // The guard of a later case is evaluated only after the `case 1` label is tested, so it does not
  // prevent the refinement.
  void laterGuardWritesSelector() {
    switch (field) {
      case 1 -> {
        @IntVal(1) Integer one = field;
      }
      case Integer x when (field = 2) == 3 -> {}
      default -> {}
    }
  }
}
