import org.checkerframework.checker.nullness.qual.Nullable;

// A write to a static field through one receiver changes the field that every receiver accesses,
// even if the types of the receivers are unrelated, as for a multi-catch exception parameter `e`,
// whose type is the union type `E1 | E2`, and a variable of type `E3`.
public class StaticFieldUnionReceiver {

  static class Base extends Exception {
    static @Nullable Object f;
  }

  static class E1 extends Base {}

  static class E2 extends Base {}

  static class E3 extends Base {}

  static void throwSomething(boolean b) throws E1, E2 {
    if (b) {
      throw new E1();
    } else {
      throw new E2();
    }
  }

  static void unionReceiver(boolean b, E3 x) {
    try {
      throwSomething(b);
    } catch (E1 | E2 e) {
      if (x.f != null) {
        e.f = null;
        // :: error: [dereference.of.nullable]
        x.f.toString();
      }
    }
  }
}
