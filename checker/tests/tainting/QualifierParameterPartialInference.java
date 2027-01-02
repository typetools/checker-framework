// A type argument inference returns a partial result, with a wrong primary annotation, for
// `QPBoxPartial.of(id(us))` while it computes the target type of `id(us)`.  The checker must not
// compute the type of the local variable `b` from that partial result.

import org.checkerframework.checker.tainting.qual.PolyTainted;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.HasQualifierParameter;

@HasQualifierParameter(Tainted.class)
class QPBoxPartial<E> {
  static <E> @PolyTainted QPBoxPartial<E> of(@PolyTainted E e) {
    throw new Error();
  }
}

class QualifierParameterPartialInference {
  static <T> T id(T t) {
    return t;
  }

  void untainted(@Untainted String us) {
    QPBoxPartial<String> b = QPBoxPartial.of(id(us));
    @Untainted QPBoxPartial<String> x = b;
  }

  void tainted(@Tainted String ts) {
    QPBoxPartial<String> c = QPBoxPartial.of(id(ts));
    // :: error: (assignment)
    @Untainted QPBoxPartial<String> y = c;
  }
}
