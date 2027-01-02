import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.HasQualifierParameter;

// A sidecast between arrays whose component classes have a qualifier parameter.  The qualifier of
// such a component is invariant, as for a cast of the component itself.
public class ArraySidecastQualifierParameter {
  interface Shared<E> {}

  @HasQualifierParameter(Tainted.class)
  interface A<E> extends Shared<E> {}

  @HasQualifierParameter(Tainted.class)
  interface B<E> extends Shared<E> {}

  void component(@Untainted A<String> a) {
    // :: error: [invariant.cast.unsafe]
    @Tainted B<String> b = (@Tainted B<String>) a;
    @Untainted B<String> b2 = (@Untainted B<String>) a;
  }

  void array(@Untainted A<String>[] a, @Tainted A<String>[] taintedA) {
    // :: warning: [cast.unsafe]
    @Tainted B<String>[] b = (@Tainted B<String>[]) a;
    @Untainted B<String>[] b2 = (@Untainted B<String>[]) a;
    @Tainted B<String>[] b3 = (@Tainted B<String>[]) taintedA;
  }

  void nestedArray(@Untainted A<String>[][] a) {
    // :: warning: [cast.unsafe]
    @Tainted B<String>[][] b = (@Tainted B<String>[][]) a;
    @Untainted B<String>[][] b2 = (@Untainted B<String>[][]) a;
  }

  interface NoParameter<E> extends Shared<E> {}

  // NoParameter has no qualifier parameter, so the qualifiers of its values can vary.
  void arrayWithoutParameter(@Tainted NoParameter<String>[] n, @Untainted NoParameter<String>[] u) {
    // :: warning: [cast.unsafe]
    @Tainted B<String>[] b = (@Tainted B<String>[]) n;
    @Untainted B<String>[] b2 = (@Untainted B<String>[]) u;
  }
}
