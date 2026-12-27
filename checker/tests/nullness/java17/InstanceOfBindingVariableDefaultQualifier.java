// @below-java17-jdk-skip-test
import org.checkerframework.checker.initialization.qual.Initialized;
import org.checkerframework.checker.initialization.qual.UnderInitialization;
import org.checkerframework.framework.qual.DefaultQualifier;
import org.checkerframework.framework.qual.TypeUseLocation;

// A default for local variables applies to a binding variable.  As for a cast, the run-time test
// cannot check the default qualifier, so the checker warns that the instanceof is unsafe, and the
// binding variable has the default qualifier (@Initialized), not the tested expression's qualifier
// (@UnderInitialization) or bottom.
@DefaultQualifier(value = Initialized.class, locations = TypeUseLocation.LOCAL_VARIABLE)
public class InstanceOfBindingVariableDefaultQualifier {

  static class Sub extends InstanceOfBindingVariableDefaultQualifier {}

  Object f;

  InstanceOfBindingVariableDefaultQualifier() {
    // :: warning: [instanceof.pattern.unsafe]
    if (this instanceof Sub s) {
      // :: error: [assignment]
      @UnderInitialization(Sub.class) Object q = s;
      @Initialized Object r = s;
    }
    f = "";
  }
}
