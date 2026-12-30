import java.util.List;
import java.util.function.Function;
import org.checkerframework.checker.nullness.qual.PolyNull;

// Checks that an implicitly typed lambda parameter has the type from the completed inference of
// the enclosing invocation, with its polymorphic qualifiers resolved.  Inferring the type argument
// of `inner()` first infers `outer(...)` with `@PolyNull` unresolved, which gives `x` the type
// `@PolyNull String`.  Inferring `outer(...)` itself gives `x` the type `@NonNull String`, because
// `s` is non-null; no later request for the type of `x` or its declaration may return the
// `@PolyNull` type.
class InferenceCacheLambdaDeclaration {
  static <T> T outer(@PolyNull String s, List<T> l, Function<@PolyNull String, T> f) {
    throw new Error();
  }

  static <U> List<U> inner() {
    throw new Error();
  }

  static <V> V id(V v) {
    return v;
  }

  void use(String s) {
    outer(s, inner(), x -> id(x).length());
  }
}
