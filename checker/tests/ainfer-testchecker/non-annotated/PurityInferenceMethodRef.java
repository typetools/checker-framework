// Inference of purity for a functional interface method that a method reference implements.  The
// method reference constrains the purity of the functional interface method, just as a lambda or
// an overriding method does.  If inference ignored the method reference, it would infer @Pure for
// `ImpureSupplier.get`, whose declaration has no body, and the validation run would report
// purity.methodref.

import org.checkerframework.checker.testchecker.ainfer.qual.AinferSibling1;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.framework.qual.EnsuresQualifierIf;

public class PurityInferenceMethodRef {

  Object obj;

  int count;

  interface ImpureSupplier {
    Object get();
  }

  Object impure() {
    count++;
    return null;
  }

  void useImpure() {
    ImpureSupplier s = this::impure;
  }

  // A method reference to a pure method does not prevent inference of @Pure for
  // `PureSupplier.get`.
  interface PureSupplier {
    Object get();
  }

  @Pure
  Object pure() {
    return null;
  }

  void usePure() {
    PureSupplier s = this::pure;
  }

  // An array constructor reference is side-effect-free, so it does not prevent inference of
  // @SideEffectFree for `ArrayMaker.make`.
  interface ArrayMaker {
    String[] make(int n);
  }

  void useArrayConstructor() {
    ArrayMaker m = String[]::new;
  }

  // A method reference to a pure method does not prevent inference of @SideEffectFree for
  // `Sink.put`, even though the type of its parameter is a type variable of `Sink`.  The bound of
  // the type variable is a class, so no override of `Sink.put` can take a parameter that holds
  // code.
  interface Sink<T extends Number> {
    int put(T n);
  }

  @Pure
  int constant(Number n) {
    return 0;
  }

  void useSink() {
    Sink<Integer> s = this::constant;
  }

  @SuppressWarnings("ainfertest")
  @EnsuresQualifierIf(expression = "#1", result = true, qualifier = AinferSibling1.class)
  boolean checkAinferSibling1(Object o) {
    return true;
  }

  // The call below unrefines the type of `obj` unless `PureSupplier.get` is side-effect-free.
  @AinferSibling1 Object callPureSupplier(PureSupplier s) {
    if (checkAinferSibling1(obj)) {
      s.get();
      // :: warning: [return]
      return obj;
    }
    return null;
  }

  // The call below unrefines the type of `obj` unless `ArrayMaker.make` is side-effect-free.
  @AinferSibling1 Object callArrayMaker(ArrayMaker m) {
    if (checkAinferSibling1(obj)) {
      m.make(1);
      // :: warning: [return]
      return obj;
    }
    return null;
  }

  // The call below unrefines the type of `obj` unless `Sink.put` is side-effect-free.
  @AinferSibling1 Object callSink(Sink<Integer> s) {
    if (checkAinferSibling1(obj)) {
      s.put(1);
      // :: warning: [return]
      return obj;
    }
    return null;
  }
}
