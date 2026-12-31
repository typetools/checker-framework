import org.checkerframework.checker.nullness.qual.*;
import org.checkerframework.dataflow.qual.Pure;

public class ConstructorPostcondition {

  class Box {
    @Nullable Object f;
  }

  @EnsuresNonNull("#1.f")
  // :: error: [contracts.postcondition]
  ConstructorPostcondition(Box b) {}

  @EnsuresNonNull("#1.f")
  ConstructorPostcondition(Box b, Object o) {
    b.f = o;
  }

  void foo(Box b) {
    ConstructorPostcondition x = new ConstructorPostcondition(b, "x");
    b.f.hashCode();
  }

  // In a constructor's contract, `this` and `super` denote the new object.  They denote neither the
  // caller's `this` nor the enclosing instance `outer` of `outer.new Inner()`.

  static class Base {
    @Nullable Object f;
  }

  static class Outer extends Base {
    @Nullable Object outerField;

    @Pure
    @Nullable Object outerGetter() {
      return outerField;
    }

    class Inner extends Base {
      @EnsuresNonNull("super.f")
      Inner() {
        super.f = "";
      }

      @EnsuresNonNull("this.f")
      Inner(int i) {
        this.f = "";
      }

      @EnsuresNonNull("outerField")
      Inner(String s) {
        outerField = "";
      }

      // This tests the postcondition, not initialization.
      @SuppressWarnings("nullness:method.invocation")
      @EnsuresNonNull("outerGetter()")
      Inner(String s, int i) {
        if (outerGetter() == null) {
          throw new Error();
        }
      }
    }

    void callsEnsuresOuterField() {
      new Inner("");
      outerField.toString();
    }

    void callsEnsuresOuterGetter() {
      new Inner("", 0);
      outerGetter().toString();
    }
  }

  static class Caller extends Base {
    void ensuresSuperField(Outer outer) {
      outer.new Inner();
      // :: error: [dereference.of.nullable]
      outer.f.toString();
      // :: error: [dereference.of.nullable]
      super.f.toString();
    }

    void ensuresThisField(Outer outer) {
      outer.new Inner(0);
      // :: error: [dereference.of.nullable]
      outer.f.toString();
      // :: error: [dereference.of.nullable]
      this.f.toString();
    }

    void ensuresOuterField(Outer outer) {
      outer.new Inner("");
      outer.outerField.toString();
    }

    void ensuresOuterGetter(Outer outer) {
      outer.new Inner("", 0);
      outer.outerGetter().toString();
    }
  }
}
