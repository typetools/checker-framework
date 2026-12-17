// @below-java17-jdk-skip-test
import org.checkerframework.checker.signedness.qual.Signed;
import org.checkerframework.checker.signedness.qual.Unsigned;

// If the qualifier written on a binding variable is incomparable to the tested expression's
// qualifier, then the binding variable has the written qualifier, as the result of a cast does.  It
// is not refined to the greatest lower bound of the two, @SignednessGlb.
public class InstanceOfBindingVariableIncomparable {

  void object(@Signed Object o) {
    // :: warning: [instanceof.pattern.unsafe]
    if (o instanceof @Unsigned Integer s) {
      // :: error: [assignment]
      @Signed Integer c = s;
      @Unsigned Integer d = s;
    }
  }

  void integer(@Signed Integer o) {
    // :: warning: [instanceof.pattern.unsafe]
    if (o instanceof @Unsigned Integer s) {
      // :: error: [assignment]
      @Signed Integer c = s;
      @Unsigned Integer d = s;
    }
  }
}
