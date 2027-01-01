// Inference of purity for a functional method whose parameter's type is a type variable of its
// class.  An overrider of such a method could specialize the type variable to a functional
// interface, and inferring a purity annotation would then newly require that purity of the
// arguments at calls to the overrider; so inference usually does not infer one.  But if the erasure
// of the type variable's bound is a class other than Object, such as String, Number, or the first
// bound of Number & Runnable, then the type variable can stand only for a subclass of that class,
// which is not a functional interface, and inference infers purity as usual.

import org.checkerframework.checker.testchecker.ainfer.qual.AinferSibling1;
import org.checkerframework.framework.qual.EnsuresQualifierIf;

public class PurityInferenceFinalTypeVariableBound {

  Object obj;

  interface FinalBound<T extends String> {
    String apply(T x);
  }

  interface ClassBound<T extends Number> {
    int apply(T x);
  }

  interface IntersectionBound<T extends Number & Runnable> {
    int apply(T x);
  }

  void lambda() {
    FinalBound<String> f = s -> "ok";
    ClassBound<Integer> c = n -> 1;
  }

  <U extends Number & Runnable> void intersectionLambda() {
    IntersectionBound<U> i = n -> 1;
  }

  @SuppressWarnings("ainfertest")
  @EnsuresQualifierIf(expression = "#1", result = true, qualifier = AinferSibling1.class)
  boolean checkAinferSibling1(Object o) {
    return true;
  }

  // The call below unrefines the type of `obj` unless inference makes `FinalBound.apply`
  // side-effect-free.
  @AinferSibling1 Object useFinalBound(FinalBound<String> f) {
    if (checkAinferSibling1(obj)) {
      f.apply("");
      // :: warning: [return]
      return obj;
    }
    return null;
  }

  // The call below unrefines the type of `obj` unless inference makes `ClassBound.apply`
  // side-effect-free.
  @AinferSibling1 Object useClassBound(ClassBound<Integer> c) {
    if (checkAinferSibling1(obj)) {
      c.apply(1);
      // :: warning: [return]
      return obj;
    }
    return null;
  }

  // The call below unrefines the type of `obj` unless inference makes `IntersectionBound.apply`
  // side-effect-free.
  <U extends Number & Runnable> @AinferSibling1 Object useIntersectionBound(
      IntersectionBound<U> i, U u) {
    if (checkAinferSibling1(obj)) {
      i.apply(u);
      // :: warning: [return]
      return obj;
    }
    return null;
  }
}
