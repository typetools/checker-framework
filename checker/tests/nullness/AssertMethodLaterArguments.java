// Java evaluates every argument of a call to an `@AssertMethod` method before the method tests its
// condition, so the arguments after the condition must not be checked as if the assertion had
// succeeded.

import java.util.function.Supplier;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.AssertMethod;

class AssertMethodLaterArguments {

  @AssertMethod
  static void assertTrue(boolean b, @Nullable Object message) {
    if (!b) {
      throw new AssertionError(message);
    }
  }

  @AssertMethod(isAssertFalse = true)
  static void assertFalse(boolean b, @Nullable Object message) {
    if (b) {
      throw new AssertionError(message);
    }
  }

  @AssertMethod(parameter = 2)
  static void assertSecond(Object first, boolean b, Object message) {
    if (!b) {
      throw new AssertionError(message);
    }
  }

  @AssertMethod
  static void assertFormat(boolean b, String format, Object... args) {
    if (!b) {
      throw new AssertionError(String.format(format, args));
    }
  }

  @AssertMethod
  static void assertSupplier(boolean b, Supplier<String> message) {
    if (!b) {
      throw new AssertionError(message.get());
    }
  }

  static void laterArgument(@Nullable Object x) {
    // :: error: [dereference.of.nullable]
    assertTrue(x != null, x.toString());
  }

  static void laterArgumentAssertFalse(@Nullable Object x) {
    // :: error: [dereference.of.nullable]
    assertFalse(x == null, x.toString());
  }

  static void argumentBeforeCondition(@Nullable Object x, @Nullable Object y) {
    // :: error: [dereference.of.nullable]
    assertSecond(x.toString(), y != null, "message");
    y.toString();
  }

  static void argumentAfterSecond(@Nullable Object x) {
    // :: error: [dereference.of.nullable]
    assertSecond("first", x != null, x.toString());
  }

  static void variableArity(@Nullable Object x) {
    // :: error: [dereference.of.nullable]
    assertFormat(x != null, "%s %s", "a", x.toString());
  }

  static void variableArityArray(@Nullable Object x) {
    // :: error: [dereference.of.nullable]
    assertFormat(x != null, "%s", new Object[] {x.toString()});
  }

  static void lambda(@Nullable Object x) {
    // :: error: [dereference.of.nullable]
    assertSupplier(x != null, () -> x.toString());
  }

  // After the call returns, the condition is known to be true.

  static void refinedAfterCall(@Nullable Object x) {
    assertTrue(x != null, "message");
    x.toString();
  }

  static void refinedAfterCallAssertFalse(@Nullable Object x) {
    assertFalse(x == null, String.valueOf(1));
    x.toString();
  }

  static void refinedAfterVariableArity(@Nullable Object x) {
    assertFormat(x != null, "%s %s", "a", 1);
    x.toString();
  }

  static void refinedAfterConditionalExpression(@Nullable Object x, boolean c) {
    assertTrue(x != null, c ? "message 1" : "message 2");
    x.toString();
  }

  static void refinedAfterLambda(@Nullable Object x) {
    assertSupplier(x != null, () -> "message");
    x.toString();
  }

  static void laterArgumentIsBoolean(@Nullable Object x, @Nullable Object y) {
    assertTrue(x != null, y != null);
    x.toString();
    // :: error: [dereference.of.nullable]
    y.toString();
  }

  static void laterArgumentReassigns(@Nullable Object x) {
    assertTrue(x != null, x = null);
    // :: error: [dereference.of.nullable]
    x.toString();
  }

  static void laterArgumentTests(@Nullable Object x) {
    assertTrue(x != null, x == null ? "null" : x.toString());
    x.toString();
  }
}
