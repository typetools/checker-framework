// @below-java17-jdk-skip-test
import org.checkerframework.checker.calledmethods.qual.CalledMethods;

// If the qualifier written on a binding variable is incomparable to the tested expression's
// qualifier, then the binding variable has the written qualifier, as the result of a cast does.
class InstanceOfBindingVariableIncomparable {

  void b() {}

  void c() {}

  void instanceofPattern(@CalledMethods("a") Object o) {
    // :: warning: [instanceof.pattern.unsafe]
    if (o instanceof @CalledMethods("b") InstanceOfBindingVariableIncomparable x) {
      x.c();
      @CalledMethods({"b", "c"}) InstanceOfBindingVariableIncomparable y = x;
      // :: error: [assignment]
      @CalledMethods({"a", "b", "c"}) InstanceOfBindingVariableIncomparable z = x;
    }
  }

  void cast(@CalledMethods("a") Object o) {
    InstanceOfBindingVariableIncomparable x =
        // :: warning: [cast.unsafe]
        (@CalledMethods("b") InstanceOfBindingVariableIncomparable) o;
    x.c();
    @CalledMethods({"b", "c"}) InstanceOfBindingVariableIncomparable y = x;
    // :: error: [assignment]
    @CalledMethods({"a", "b", "c"}) InstanceOfBindingVariableIncomparable z = x;
  }
}
