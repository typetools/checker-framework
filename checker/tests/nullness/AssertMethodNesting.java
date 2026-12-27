// The arguments after the condition of a call to an `@AssertMethod` method are translated twice.
// Test that the size of the CFG is not exponential in the nesting depth of such calls.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.AssertMethod;

class AssertMethodNesting {

  @AssertMethod
  static Object f(boolean b, @Nullable Object message) {
    if (!b) {
      throw new AssertionError(message);
    }
    return "";
  }

  // The nesting depth is 15.  Without a limit on the nesting, the CFG would contain 2^15 copies of
  // the innermost argument.  The outermost call is still treated as an assertion.
  static void deeplyNested(boolean b, @Nullable Object x) {
    f(
        x != null,
        f(
            b,
            f(
                b,
                f(
                    b,
                    f(b, f(b, f(b, f(b, f(b, f(b, f(b, f(b, f(b, f(b, f(b, "message")))))))))))))));
    x.toString();
  }

  static void deeplyNestedDereference(boolean b, @Nullable Object x) {
    // :: error: [dereference.of.nullable]
    f(x != null, f(b, f(b, f(b, f(b, f(b, x.toString()))))));
  }

  // The innermost call is at the maximum depth at which a call is treated as an assertion.
  static void maximumDepth(boolean b, @Nullable Object x) {
    f(b, f(b, f(b, f(x != null, "message"))));
    x.toString();
  }

  // The innermost call is nested too deeply to be treated as an assertion.
  static void beyondMaximumDepth(boolean b, @Nullable Object x) {
    f(b, f(b, f(b, f(b, f(x != null, "message")))));
    // :: error: [dereference.of.nullable]
    x.toString();
  }
}
