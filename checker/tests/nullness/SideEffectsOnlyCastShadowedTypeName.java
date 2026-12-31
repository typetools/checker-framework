// The type of a cast in an expression of an annotation names a type, even if a field of the same
// name is in scope.  The type may be an inherited member class or a type parameter of an enclosing
// class.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SideEffectsOnlyCastShadowedTypeName {

  static class Box {
    @Nullable Object content;
  }

  static class Holder {
    // A field whose name is the simple name of a class.
    Object String = new Object();

    Box box = new Box();

    @Pure
    Box lookup(@Nullable String key) {
      return box;
    }

    @SideEffectsOnly("this.lookup((String) null)")
    void clearLookupNull() {
      lookup((String) null).content = null;
    }

    @SideEffectsOnly("this.lookup((java.lang.String) null)")
    void clearLookupNullQualified() {
      lookup((java.lang.String) null).content = null;
    }
  }

  static class Base {
    // A nested class whose simple name is that of a class in java.lang.
    static class String {}
  }

  static class InheritingHolder extends Base {
    Box box = new Box();

    @Pure
    Box lookup(@Nullable String key) {
      return box;
    }

    // `String` names the inherited class `Base.String`, not `java.lang.String`.
    @SideEffectsOnly("this.lookup((String) null)")
    void clearLookupNull() {
      lookup((String) null).content = null;
    }

    @SideEffectsOnly("this.lookup((InheritingHolder.String) null)")
    void clearLookupNullQualified() {
      lookup((InheritingHolder.String) null).content = null;
    }
  }

  static class PrivateBase {
    private static class String {}
  }

  static class NonInheritingHolder extends PrivateBase {
    Box box = new Box();

    @Pure
    Box lookup(java.lang.@Nullable String key) {
      return box;
    }

    // `String` names `java.lang.String`, because a private class is not inherited.
    @SideEffectsOnly("this.lookup((String) null)")
    void clearLookupNull() {
      lookup((java.lang.String) null).content = null;
    }
  }

  interface Left {
    static class Token {}
  }

  interface Right {
    static class Token {}
  }

  static class AmbiguousHolder implements Left, Right {
    Box box = new Box();

    @Pure
    Box lookup(@Nullable Object key) {
      return box;
    }

    // `Token` is ambiguous, because this class inherits both `Left.Token` and `Right.Token`.
    @SideEffectsOnly("this.lookup((Token) null)")
    // :: error: (flowexpr.parse.error.sideeffectsonly)
    void clearLookupNull() {}

    @SideEffectsOnly("this.lookup((AmbiguousHolder.Token) null)")
    // :: error: (flowexpr.parse.error.sideeffectsonly)
    void clearLookupNullQualified() {}

    @SideEffectsOnly("this.lookup((Left.Token) null)")
    void clearLookupNullUnambiguous() {
      lookup((Left.Token) null).content = null;
    }
  }

  // The declared `Token` hides the inherited ones.
  static class HidingHolder implements Left, Right {
    static class Token {}

    Box box = new Box();

    @Pure
    Box lookup(@Nullable Token key) {
      return box;
    }

    @SideEffectsOnly("this.lookup((Token) null)")
    void clearLookupNull() {
      lookup((Token) null).content = null;
    }
  }

  interface SubLeft1 extends Left {}

  interface SubLeft2 extends Left {}

  // `Token` is not ambiguous, because both inheritance paths lead to `Left.Token`.
  static class DiamondHolder implements SubLeft1, SubLeft2 {
    Box box = new Box();

    @Pure
    Box lookup(@Nullable Token key) {
      return box;
    }

    @SideEffectsOnly("this.lookup((Token) null)")
    void clearLookupNull() {
      lookup((Token) null).content = null;
    }
  }

  // The type parameter's name is the simple name of a class in java.lang.
  static class TypeParameterHolder<String> {
    Box objectBox = new Box();
    Box stringBox = new Box();

    @Pure
    Box lookup(@Nullable Object key) {
      return objectBox;
    }

    @Pure
    Box lookup(java.lang.@Nullable String key) {
      return stringBox;
    }

    // `String` names the type parameter, so the annotation's call is to `lookup(Object)`.
    @SideEffectsOnly("this.lookup((String) null)")
    @SuppressWarnings("nullness:cast.unsafe") // cast of null to a type variable
    void clearLookupNull() {
      lookup((String) null).content = null;
    }

    @SideEffectsOnly("this.lookup((String) null)")
    void clearLookupNullOtherOverload() {
      // :: error: (purity.incorrect.sideeffectsonly)
      lookup((java.lang.String) null).content = null;
    }

    class Inner {
      // `String` names the type parameter of the outer class.
      @SideEffectsOnly("TypeParameterHolder.this.lookup((String) null)")
      @SuppressWarnings("nullness:cast.unsafe") // cast of null to a type variable
      void clearLookupNull() {
        TypeParameterHolder.this.lookup((String) null).content = null;
      }
    }

    static class StaticNested {
      Box box = new Box();

      @Pure
      Box lookup(@Nullable Object key) {
        return box;
      }

      // The outer class's type parameter cannot be used in a static nested class.
      @SideEffectsOnly("this.lookup((String) null)")
      // :: error: (flowexpr.parse.error.sideeffectsonly)
      void clearLookupNull() {}
    }
  }

  // A declared member class shadows a type parameter.
  static class MemberShadowsTypeParameterHolder<String> {
    static class String {}

    Box objectBox = new Box();
    Box stringBox = new Box();

    @Pure
    Box lookup(@Nullable Object key) {
      return objectBox;
    }

    @Pure
    Box lookup(MemberShadowsTypeParameterHolder.@Nullable String key) {
      return stringBox;
    }

    @SideEffectsOnly("this.lookup((String) null)")
    void clearLookupNull() {
      lookup((String) null).content = null;
    }
  }

  // A type parameter shadows an inherited member class.
  static class TypeParameterShadowsInheritedHolder<String> extends Base {
    Box objectBox = new Box();
    Box stringBox = new Box();

    @Pure
    Box lookup(@Nullable Object key) {
      return objectBox;
    }

    @Pure
    Box lookup(Base.@Nullable String key) {
      return stringBox;
    }

    @SideEffectsOnly("this.lookup((String) null)")
    @SuppressWarnings("nullness:cast.unsafe") // cast of null to a type variable
    void clearLookupNull() {
      lookup((String) null).content = null;
    }
  }

  static class Caller {
    void callee(Holder h) {
      h.box.content = new Object();
      h.clearLookupNull();
      // :: error: (dereference.of.nullable)
      h.box.content.toString();
    }

    void calleeQualified(Holder h) {
      h.box.content = new Object();
      h.clearLookupNullQualified();
      // :: error: (dereference.of.nullable)
      h.box.content.toString();
    }
  }
}
