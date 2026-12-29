// Test that an assignment to a field of an array element discards a refinement of the same field of
// another expression, if the element's type is an intersection type whose first bound is a type
// variable.  The element's type is `T & Tag`, but the run-time class of the array is `D[]` or a
// supertype of it, so an element need not be a `Tag`, nor even a `D`.

import org.checkerframework.checker.nullness.qual.Nullable;

public class IntersectionTypeVariableFirstAliasing {

  interface Tag {}

  static class Base {
    @Nullable Object f;
  }

  static class D extends Base {}

  static class DT extends D implements Tag {}

  static class E extends Base {}

  static class Box<B extends Tag> {
    B value;

    Box(B value) {
      this.value = value;
    }

    B get() {
      return value;
    }
  }

  @SafeVarargs
  static <X> X[] pack(X... values) {
    return values;
  }

  static <T extends D> void m(Box<? extends T> box, E e) {
    var a = pack(box.get());
    Object[] wide = a;
    wide[0] = e;
    if (e.f != null) {
      a[0].f = null;
      // :: error: [dereference.of.nullable]
      e.f.toString();
    }
  }

  // Running this program throws a NullPointerException.
  public static void main(String[] args) {
    E e = new E();
    e.f = "x";
    IntersectionTypeVariableFirstAliasing.<DT>m(new Box<DT>(new DT()), e);
  }
}
