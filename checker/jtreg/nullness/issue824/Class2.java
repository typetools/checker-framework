/*
 * @test
 * @summary Test case for Issue 824 https://github.com/typetools/checker-framework/issues/824
 * The defaults for type variable upper bounds with type Object changed since
 * the issue was filed.  So, this test case has been changed so that
 * annotations on type variable bounds in stub files is still tested.
 * @compile -Xlint:unchecked ../issue824lib/Class1.java
 * @compile/fail/ref=Class2.goal -XDrawDiagnostics -Xlint:unchecked -processor org.checkerframework.checker.nullness.NullnessChecker -Anomsgtext Class2.java -Astubs=Class1.astub
 * @compile -Xlint:unchecked -processor org.checkerframework.checker.nullness.NullnessChecker -Anomsgtext Class2.java
 */

import org.checkerframework.checker.nullness.qual.Nullable;

public class Class2<X> extends Class1<X> {
  // Within this class, `Gen` means `Class1<X>.Gen`, which is not a `Class1<@Nullable X>.Gen`.
  void call(Class1<@Nullable X> class1, Class1<@Nullable X>.Gen<@Nullable X> gen) {
    class1.methodTypeParam(null);
    class1.classTypeParam(null);

    class1.wildcardExtends(gen);
    class1.wildcardSuper(gen);
  }

  // The stub file declares the upper bound of the overridden method's type parameter as
  // @NonNull Object.  Widening the upper bound is legal, because it permits more type arguments.
  @Override
  public <T> T methodTypeParam(T t) {
    return super.methodTypeParam(t);
  }
}
