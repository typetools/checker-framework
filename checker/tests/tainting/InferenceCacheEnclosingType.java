// Type argument inference runs twice for make(id("")): once with the declared type of make(), in
// which @PolyTainted is solved for as a qualifier variable, and once with its type after
// polymorphic qualifiers are resolved.  The two types differ only in the enclosing type of the
// return type, and they lead to different type arguments, so a cached result for one must not be
// used for the other.  The type argument inferred from the resolved type, @Tainted String, violates
// T's bound.
//
// For make(), which has no argument whose type depends on inference, polymorphic qualifiers are
// resolved before both inferences, so the first inference fails.

import org.checkerframework.checker.tainting.qual.PolyTainted;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class InferenceCacheEnclosingType {
  static class Outer<X> {
    class Inner {}
  }

  static <T extends @Untainted Object> Outer<@PolyTainted T>.Inner make() {
    throw new RuntimeException();
  }

  static <T extends @Untainted Object> Outer<@PolyTainted T>.Inner make(Object o) {
    throw new RuntimeException();
  }

  static <U> U id(U u) {
    return u;
  }

  void noArgument() {
    // :: error: (type.arguments.not.inferred)
    Outer<@Tainted String>.Inner inner = make();
  }

  void polyExpressionArgument() {
    // :: error: (type.argument)
    Outer<@Tainted String>.Inner inner = make(id(""));
  }
}
