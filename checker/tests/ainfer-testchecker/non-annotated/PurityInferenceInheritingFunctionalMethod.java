// Inference of purity for the methods through which a call can run a lambda, when one of those
// methods overrides another and therefore inherits its purity annotations.  `Child.run` overrides
// `Parent.run`, so a purity annotation inferred for `Parent.run` applies to `Child.run` too.  A
// call to `Child.run` passes an impure lambda, so inference must infer neither @SideEffectFree nor
// @Pure for `Child.run`, and therefore not for `Parent.run` either, even though nothing that is
// passed to `Parent.run` constrains it.  Otherwise, the validation run would report
// purity.functional.argument.
//
// This test checks only the end-to-end result.  It does not isolate the check in
// `BaseTypeVisitor.kindsSafeToInferWithInheritors` that infers only the written purity kinds for a
// method such as `Parent.run`, whose parameter has a class type variable as its type.  That check
// protects overriders that are not in the program being analyzed.  An overrider in the program,
// such as `Child.run` or `Impl.run`, is itself visited, and inference records `@Impure` for the
// method that it overrides, because the overrider's functional-interface parameter would make any
// other purity annotation newly constrain its callers.  Whole-program inference takes the least
// upper bound of that and of what a lambda contributes, so `Parent.run` is inferred `@Impure` even
// without the check.  This test harness analyzes every file in the test directory, so it cannot
// contain an overrider that is not in the program.

public class PurityInferenceInheritingFunctionalMethod {

  int count;

  // The annotation makes a parameter of type Callback hold code whose purity a callee can require.
  @FunctionalInterface
  interface Callback {
    int get();
  }

  interface Parent<T> {
    int run(T f);
  }

  interface Child extends Parent<Callback> {
    @Override
    int run(Callback f);
  }

  void lambda() {
    Child child = f -> 0;
    child.run(() -> count++);
  }

  // `Impl.run` overrides `Parent2.run`, but no lambda can run `Impl.run`, so it is not among the
  // methods through which a call can run the lambda below.  A purity annotation inferred for
  // `Parent2.run` from that lambda would apply to `Impl.run` too, and the call that passes an
  // impure lambda to `Impl.run` would then be an error.
  //
  // This case does not by itself test the guard against such unseen overriders
  // (`mightHaveFunctionalParameterInOverrider`).  Inference also visits `Impl.run`, whose inferred
  // purity is empty because it would newly constrain the `Callback` argument, and propagates that
  // empty purity to `Parent2.run`, which makes `Parent2.run` impure anyway.  Testing the guard
  // would require an overrider that only the validation run sees, which the ainfer tests do not
  // support.

  interface Parent2<T> {
    int run(T f);
  }

  static class Impl implements Parent2<Callback> {
    @Override
    public int run(Callback f) {
      return 0;
    }
  }

  void unseenOverrider(Impl impl) {
    Parent2<String> parent = f -> 0;
    impl.run(() -> count++);
  }
}
