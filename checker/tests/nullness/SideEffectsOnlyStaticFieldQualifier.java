import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A static field has one value, whatever the qualifier through which code accesses it, so a call
// that side-effects an expression that contains a static field discards the refinement of an
// expression that accesses the field through another qualifier.
public class SideEffectsOnlyStaticFieldQualifier {

  static class Box {
    @Nullable Object x;

    @Pure
    @Nullable Object getX() {
      return x;
    }
  }

  // No object is both a String[] and an Integer[], so `arr` and `otherArr` are different arrays.
  // If
  // they might be the same array, then a call that side-effects `arr[0]` might change
  // `otherArr[0]`.
  static class Base {
    static @Nullable String[] arr = new @Nullable String[1];
    static @Nullable Integer[] otherArr = new @Nullable Integer[1];
    static Box box = new Box();
  }

  static class A extends Base {
    // A String, which cannot be an array.  If `f` were an Object, then a call that side-effects `f`
    // might modify the object that it holds, which might be `otherArr`.
    static @Nullable String f;

    @Pure
    static @Nullable Object getF(Object unused) {
      return f;
    }
  }

  static class B extends Base {}

  @SideEffectsOnly("Base.arr[0]")
  static void clearElement() {
    Base.arr[0] = null;
  }

  @SideEffectsOnly("A.arr[0]")
  static void clearElementViaSubclass() {
    A.arr[0] = null;
  }

  @SideEffectsOnly("Base.box.x")
  static void clearBox() {
    Base.box.x = null;
  }

  @SideEffectsOnly("A.f")
  static void clearF() {
    A.f = null;
  }

  @Pure
  static @Nullable Object firstElement(@Nullable Object[] array) {
    return array[0];
  }

  void element() {
    if (B.arr[0] != null) {
      clearElement();
      // :: error: (dereference.of.nullable)
      Base.arr[0].toString();
    }
  }

  void elementSameQualifier() {
    if (B.arr[0] != null) {
      clearElement();
      // :: error: (dereference.of.nullable)
      B.arr[0].toString();
    }
  }

  void elementSiblingQualifier() {
    if (B.arr[0] != null) {
      clearElementViaSubclass();
      // :: error: (dereference.of.nullable)
      B.arr[0].toString();
    }
  }

  void callReceiver() {
    if (B.box.getX() != null) {
      clearBox();
      // :: error: (dereference.of.nullable)
      Base.box.getX().toString();
    }
  }

  void callArgument() {
    if (firstElement(B.arr) != null) {
      clearElement();
      // :: error: (dereference.of.nullable)
      firstElement(Base.arr).toString();
    }
  }

  // The qualifier `A` is what relates the stored call to the side-effected expression.
  void staticCall() {
    if (A.getF(Base.otherArr) != null) {
      clearF();
      // :: error: (dereference.of.nullable)
      A.getF(Base.otherArr).toString();
    }
  }

  // The call does not side-effect a different static field.
  void otherField() {
    if (B.otherArr[0] != null) {
      clearElement();
      Base.otherArr[0].toString();
    }
  }
}
