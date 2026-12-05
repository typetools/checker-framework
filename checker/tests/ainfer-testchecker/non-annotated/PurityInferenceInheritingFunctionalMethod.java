// Inference of purity for the methods through which a call can run a lambda, when one of those
// methods overrides another and therefore inherits its purity annotations.  `Child.run` overrides
// `Parent.run`, so a purity annotation inferred for `Parent.run` applies to `Child.run` too.  A
// call to `Child.run` passes an impure lambda, so inference must infer neither @SideEffectFree nor
// @Pure for `Child.run`, and therefore not for `Parent.run` either, even though nothing that is
// passed to `Parent.run` constrains it.  Otherwise, the validation run would report
// purity.functional.argument.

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
}
