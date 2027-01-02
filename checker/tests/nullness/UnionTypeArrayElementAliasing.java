import org.checkerframework.checker.nullness.qual.Nullable;

// An element of an array whose component type is a union type can be an object of a sibling class
// of the alternatives, stored through a view of the array as an array of their supertype.
public class UnionTypeArrayElementAliasing {

  static class Base extends RuntimeException {
    @Nullable String f;
  }

  static class E1 extends Base {}

  static class E2 extends Base {}

  static class E3 extends Base {}

  @SafeVarargs
  static <T> T[] pack(T... values) {
    return values;
  }

  static void siblingInUnionArray(Runnable r, E3 third) {
    try {
      r.run();
    } catch (E1 | E2 e) {
      var a = pack(e);
      Base[] wide = a;
      wide[0] = third;
      if (third.f != null) {
        // `a[0]` and `third` are the same object, so this assignment sets `third.f` to null.
        a[0].f = null;
        // :: error: [dereference.of.nullable]
        third.f.length();
      }
    }
  }
}
