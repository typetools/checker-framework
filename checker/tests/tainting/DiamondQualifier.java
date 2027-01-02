// Test the qualifier of a class instance creation that uses a diamond and is an argument of a
// generic method call.

import org.checkerframework.checker.tainting.qual.PolyTainted;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

class DiamondQualifier {
  static class Box<Q> {
    Box(Q q) {}
  }

  static class UntaintedBox<Q> {
    @SuppressWarnings({"inconsistent.constructor.type", "super.invocation"})
    @Untainted UntaintedBox(Q q) {}
  }

  static class PolyBox<Q> {
    @SuppressWarnings({"inconsistent.constructor.type", "super.invocation"})
    @PolyTainted PolyBox(@PolyTainted Q q) {}
  }

  static <T> T id(T t) {
    return t;
  }

  @SuppressWarnings("cast.unsafe.constructor.invocation")
  void explicitQualifier() {
    @Untainted Box<String> a = id(new @Untainted Box<String>("x"));
    @Untainted Box<String> b = id(new @Untainted Box<>("x"));
    // :: error: [assignment] :: error: [type.arguments.not.inferred]
    @Untainted Box<String> c = id(new @Tainted Box<>("x"));
    // :: error: [assignment] :: error: [type.arguments.not.inferred]
    @Untainted Box<String> d = id(new Box<>("x"));
  }

  void constructorQualifier() {
    @Untainted UntaintedBox<String> a = id(new UntaintedBox<String>("x"));
    @Untainted UntaintedBox<String> b = id(new UntaintedBox<>("x"));
    // :: error: [assignment] :: error: [type.arguments.not.inferred]
    @Untainted UntaintedBox<String> c = id(new @Tainted UntaintedBox<>("x"));
  }

  // The `@PolyTainted` of the constructor differs from the `@PolyTainted` of this method.
  @PolyTainted PolyBox<@Tainted String> polyConstructor(@PolyTainted String p, @Tainted String t) {
    // :: error: [return] :: error: [type.arguments.not.inferred]
    return id(new PolyBox<@Tainted String>(t));
  }

  @PolyTainted PolyBox<@Tainted String> polyConstructorDiamond(@PolyTainted String p, @Tainted String t) {
    // :: error: [return] :: error: [type.arguments.not.inferred]
    return id(new PolyBox<>(t));
  }
}
