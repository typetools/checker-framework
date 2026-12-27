// @below-java17-jdk-skip-test
import org.checkerframework.checker.fenum.qual.Fenum;
import org.checkerframework.checker.fenum.qual.FenumBottom;

// If the qualifier written on a binding variable is incomparable to the tested expression's
// qualifier, then the binding variable has the written qualifier, as the result of a cast does.  It
// is not refined to bottom.
public class InstanceOfBindingVariableIncomparable {

  void incomparable(@Fenum("A") Object o) {
    // :: warning: [instanceof.pattern.unsafe]
    if (o instanceof @Fenum("B") String s) {
      @Fenum("B") String b = s;
      // :: error: [assignment]
      @Fenum("A") String a = s;
      // :: error: [assignment]
      @Fenum("C") String c = s;
      // :: error: [assignment]
      @FenumBottom String bottom = s;
    }
  }

  void cast(@Fenum("A") Object o) {
    // :: warning: [cast.unsafe]
    String s = (@Fenum("B") String) o;
    @Fenum("B") String b = s;
    // :: error: [assignment]
    @Fenum("A") String a = s;
  }
}
