// A method reference to a varargs method, whose target is an intersection type, is checked against
// the functional method of each bound, with the same mapping of arguments to parameters.
// `StringFunc.run` is the functional method, because its return type is more specific, and the
// method reference is checked against `NullableArrayFunc.run` too.  A call through
// `NullableArrayFunc.run` can pass a null array.  See also
// framework/tests/all-systems/MethodRefVarargsArity.java.

import org.checkerframework.checker.nullness.qual.Nullable;

public class MethodRefVarargsArityIntersection {

  interface StringFunc {
    String run(String... args);
  }

  interface NullableArrayFunc {
    Object run(String @Nullable ... args);
  }

  // Applicable only in variable-arity mode:  `first` receives the String[] and `rest` is empty.
  // If `rest` received the String[] instead, the method reference would satisfy both contracts.
  static String consume(Object first, Object @Nullable ... rest) {
    return "";
  }

  static String consumeNullable(@Nullable Object first, Object... rest) {
    return "";
  }

  // Applicable in fixed-arity mode:  `rest` receives the String[].
  static String consumeVarargs(String... rest) {
    return "";
  }

  static String consumeNullableVarargs(String @Nullable ... rest) {
    return "";
  }

  static <T extends StringFunc & NullableArrayFunc> void takeIntersection(T t) {}

  void declaredTarget() {
    // Only the functional method's contract applies, and its array is non-null.
    StringFunc f1 = MethodRefVarargsArityIntersection::consume;
    StringFunc f2 = MethodRefVarargsArityIntersection::consumeVarargs;
  }

  void intersectionTargets() {
    // :: error: [methodref.param]
    takeIntersection(MethodRefVarargsArityIntersection::consume);
    takeIntersection(MethodRefVarargsArityIntersection::consumeNullable);
    // :: error: [methodref.param]
    takeIntersection(MethodRefVarargsArityIntersection::consumeVarargs);
    takeIntersection(MethodRefVarargsArityIntersection::consumeNullableVarargs);
    // :: error: [methodref.param]
    Object f1 = (StringFunc & NullableArrayFunc) MethodRefVarargsArityIntersection::consume;
    Object f2 = (StringFunc & NullableArrayFunc) MethodRefVarargsArityIntersection::consumeNullable;
  }
}
