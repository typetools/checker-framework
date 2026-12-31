// @below-java17-jdk-skip-test
import org.checkerframework.checker.initialization.qual.Initialized;
import org.checkerframework.checker.initialization.qual.UnderInitialization;

// A binding variable with no written qualifier has the tested expression's qualifier
// (@UnderInitialization), not bottom.
public class InstanceOfBindingVariableInitialization {

  static class Sub extends InstanceOfBindingVariableInitialization {}

  Object f;

  InstanceOfBindingVariableInitialization() {
    if (this instanceof Sub s) {
      // `s` is @UnderInitialization(Object.class), which is not a subtype of the declared type of
      // `q`.
      // :: error: [assignment]
      @UnderInitialization(Sub.class) Object q = s;
      // `s` is the receiver, which is not yet initialized, so `s` is not @Initialized.  This also
      // checks that `s` is not refined to bottom.
      // :: error: [assignment]
      @Initialized Object r = s;
    }
    f = "";
  }
}
