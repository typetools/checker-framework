// An annotation on a use of a type parameter within its own bound, such as `@Nullable S` in `S
// extends Box<@Nullable S>`, applies to that use only, not to every use of the type parameter.

import org.checkerframework.checker.initialization.qual.Initialized;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;

public class AnnotatedRecursiveBound {
  interface Box<T extends @Nullable Object> {
    T get();
  }

  static class NullableUse<S extends Box<@Nullable S>> {
    void m(S s) {
      s.toString();
      // :: error: (dereference.of.nullable)
      s.get().toString();
    }
  }

  static class NonNullUse<S extends @Nullable Box<@NonNull S>> {
    void possiblyNull(S s) {
      // :: error: (dereference.of.nullable)
      s.toString();
    }

    void nonNull(@NonNull S s) {
      s.get().toString();
      s.get().get().toString();
    }
  }

  // `@Initialized` and `@Nullable` are in different hierarchies, so the bound of `@Initialized B`
  // is still `@Nullable`.  The type of `this.a` comes from the class's element, and the type of the
  // formal parameter `a` comes from a tree.
  static class NullableTypeVariableBound<
      C extends Object, B extends @Nullable C, A extends Box<@Initialized B>> {
    A a;

    NullableTypeVariableBound(A a) {
      this.a = a;
    }

    void fromTree(A a) {
      // :: error: (dereference.of.nullable)
      a.get().toString();
    }

    void fromElement() {
      // :: error: (dereference.of.nullable)
      this.a.get().toString();
    }
  }

  // The `@Nullable` on `C` in the bound of `B` does not apply to the use of `C` in `Box<C>`.  The
  // types of `this.a` and `this.b` come from the class's element, and the types of the formal
  // parameters `a` and `b` come from trees.
  static class NullableRecursiveTypeVariableBound<
      C extends Box<C>, B extends @Nullable C, A extends Box<@Initialized B>> {
    A a;
    B b;

    NullableRecursiveTypeVariableBound(A a, B b) {
      this.a = a;
      this.b = b;
    }

    void fromTree(A a, B b) {
      // The dereferenced expression is nullable, but the result of the last call is not.
      // :: error: (dereference.of.nullable)
      C c1 = a.get().get();
      c1.toString();
      // :: error: (dereference.of.nullable)
      C c2 = b.get();
      c2.toString();
    }

    void fromTreeRefined(B b) {
      if (b != null) {
        b.get().toString();
      }
    }

    void fromElement() {
      // The dereferenced expression is nullable, but the result of the last call is not.
      // :: error: (dereference.of.nullable)
      C c1 = this.a.get().get();
      c1.toString();
      // :: error: (dereference.of.nullable)
      C c2 = this.b.get();
      c2.toString();
    }
  }

  // The annotation on `S` in the type of a formal parameter does not apply to the use of `S` in
  // `Box<S>`.  For example, if `NullBox` implements `Box<@Nullable NullBox>`, then `S` can be
  // `@Nullable NullBox`, and `NullBox.get()` can return null even though its receiver is non-null.
  static class AnnotatedFormalParameter {
    static <S extends @Nullable Box<S>> @PolyNull S polyNull(@PolyNull S s) {
      if (s == null) {
        return null;
      }
      // :: error: (return)
      return s.get();
    }

    static <S extends @Nullable Box<S>> @NonNull S nonNull(@NonNull S s) {
      // :: error: (return)
      return s.get();
    }

    static <S extends Box<S>> @PolyNull S nonNullBound(@PolyNull S s) {
      if (s == null) {
        return null;
      }
      return s.get();
    }
  }
}
