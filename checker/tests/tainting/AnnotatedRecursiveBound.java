// An annotation on a use of a type parameter within its own bound, such as `@Untainted S` in `S
// extends Box<@Untainted S>`, applies to that use only, not to every use of the type parameter.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class AnnotatedRecursiveBound {
  interface Box<T> {
    T get();
  }

  interface Pair<A, B> {
    A first();

    B second();
  }

  interface Mark {}

  static class UntaintedUse<S extends Box<@Untainted S>> {
    void m(S s) {
      // :: error: (assignment)
      @Untainted Object a = s;
      @Untainted Object b = s.get();
      @Untainted Object c = s.get().get();
    }
  }

  static class TaintedUse<S extends Box<@Tainted S>> {
    S unannotated(S s) {
      return s;
    }

    S annotated(S s) {
      // :: error: (return)
      return s.get();
    }
  }

  static class AnnotatedAndUnannotatedUse<S extends Pair<@Untainted S, S>> {
    void m(S s) {
      @Untainted Object a = s.first();
      // :: error: (assignment)
      @Untainted Object b = s.second();
      @Untainted Object c = s.first().first();
      // :: error: (assignment)
      @Untainted Object d = s.first().second();
    }
  }

  static class IntersectionBound<S extends Mark & Box<@Untainted S>> {
    void m(S s) {
      // :: error: (assignment)
      @Untainted Object a = s;
      @Untainted Object b = s.get();
      @Untainted Object c = s.get().get();
    }
  }

  static class MutuallyRecursive<T extends Box<@Untainted S>, S extends T> {
    void m(S s, T t) {
      // :: error: (assignment)
      @Untainted Object a = s;
      // :: error: (assignment)
      @Untainted Object b = t;
      @Untainted Object c = s.get();
      @Untainted Object d = s.get().get();
    }
  }

  static class MutuallyRecursiveAnnotatedBound<T extends Box<@Untainted S>, S extends @Tainted T> {
    void m(S s, T t) {
      // :: error: (assignment)
      @Untainted Object a = s;
      // :: error: (assignment)
      @Untainted Object b = t;
      @Untainted Object c = t.get();
      @Untainted Object d = t.get().get();
      @Untainted Object e = t.get().get().get();
      @Untainted Object f = s.get();
      @Untainted Object g = s.get().get();
      @Untainted Object h = s.get().get().get();
    }
  }

  // The type of `this.s` comes from the class's element, and the type of `s` comes from a tree.
  static class Field<S extends Box<@Untainted S>> {
    S s;

    Field(S s) {
      this.s = s;
    }

    void m(Field<S> other) {
      // :: error: (assignment)
      @Untainted Object a = other.s;
      @Untainted Object b = other.s.get();
    }
  }

  static class MutuallyRecursiveFields<A extends Box<@Untainted B>, B extends Box<@Untainted A>> {
    A a;
    B b;

    MutuallyRecursiveFields(A a, B b) {
      this.a = a;
      this.b = b;
    }

    void m() {
      // :: error: (assignment)
      @Untainted Object a0 = a;
      // :: error: (assignment)
      @Untainted Object b0 = b;
      @Untainted Object a1 = a.get();
      @Untainted Object a3 = a.get().get().get();
    }
  }

  static class TypeVariableBoundFields<T extends Box<@Untainted S>, S extends T> {
    T t;
    S s;

    TypeVariableBoundFields(T t, S s) {
      this.t = t;
      this.s = s;
    }

    void m(TypeVariableBoundFields<T, S> other) {
      // :: error: (assignment)
      @Untainted Object a = other.t;
      // :: error: (assignment)
      @Untainted Object b = other.s;
      @Untainted Object c = other.s.get();
    }
  }

  // The annotated use of a type parameter in another's bound has the bound that it is declared
  // with.
  static class AnnotatedChain<C, B extends Box<@Untainted C>, A extends Box<@Untainted B>> {
    A a;

    AnnotatedChain(A a) {
      this.a = a;
    }
  }

  static class AnnotatedCycle<
      A extends Box<@Untainted B>, B extends Box<@Untainted C>, C extends Box<@Untainted A>> {
    A a;

    AnnotatedCycle(A a) {
      this.a = a;
    }
  }

  // The annotation on `C` in the bound of `B` does not apply to the use of `C` in `Box<C>`.
  static class AnnotatedUseOfRecursive<C extends Box<C>, B extends @Untainted C> {
    B b;

    AnnotatedUseOfRecursive(B b) {
      this.b = b;
    }

    void fromTree(B b) {
      @Untainted Object b0 = b;
      // :: error: (assignment)
      @Untainted Object b1 = b.get();
    }

    void fromElement() {
      @Untainted Object b0 = this.b;
      // :: error: (assignment)
      @Untainted Object b1 = this.b.get();
    }
  }

  static class ArrayUse<S extends Box<@Untainted S[]>> {
    void m(S s) {
      // :: error: (assignment)
      @Untainted Object a = s;
      @Untainted Object b = s.get()[0];
    }
  }

  static class WildcardUse<S extends Box<? extends @Untainted S>> {
    void m(S s) {
      // :: error: (assignment)
      @Untainted Object a = s;
      @Untainted Object b = s.get();
      @Untainted Object c = s.get().get();
    }
  }

  <S extends Box<@Untainted S>> void untaintedUse(S s) {
    // :: error: (assignment)
    @Untainted Object a = s;
    @Untainted Object b = s.get();
    @Untainted Object c = s.get().get();
  }

  <S extends Pair<@Untainted S, S>> void annotatedAndUnannotatedUse(S s) {
    @Untainted Object a = s.first();
    // :: error: (assignment)
    @Untainted Object b = s.second();
    @Untainted Object c = s.first().first();
    // :: error: (assignment)
    @Untainted Object d = s.first().second();
  }

  <S extends Box<S>> void unannotatedUse(S s) {
    // :: error: (assignment)
    @Untainted Object a = s.get();
  }

  // The annotation on the type of `s` does not apply to the use of `S` in `Box<S>`.
  <S extends Box<S>> void annotatedParameter(@Untainted S s) {
    @Untainted Object a = s;
    // :: error: (assignment)
    @Untainted Object b = s.get();
  }

  <S extends Mark & Box<@Untainted S>> void intersectionBound(S s) {
    // :: error: (assignment)
    @Untainted Object a = s;
    @Untainted Object b = s.get();
    @Untainted Object c = s.get().get();
  }
}
