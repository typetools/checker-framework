import java.util.List;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

// The primary qualifier of each cast type equals the qualifier upper bound of its class, but with
// -AcheckCastElementType the type arguments must still be checked.
public class CastToTopBoundType {
  @SuppressWarnings("unchecked")
  void untaintedElements(@Tainted Object taintedObject) {
    // :: warning: [cast.unsafe]
    List<@Untainted String> l = (List<@Untainted String>) taintedObject;
  }

  void safeUpcast(@Tainted List<@Untainted String> list) {
    List<@Untainted String> l = (@Tainted List<@Untainted String>) list;
  }

  void nullLiteral() {
    // The only value of the null type is null, so the type arguments need not be checked.
    List<@Untainted String> l = (@Tainted List<@Untainted String>) null;
  }

  @Untainted interface Trusted {}

  @Untainted interface TrustedList<T> extends List<T> {}

  void declarationBound(@Tainted Object taintedObject) {
    // Every value of type Trusted is @Untainted.
    @Untainted Trusted t = (@Untainted Trusted) taintedObject;
  }

  void declarationBoundTypeArguments(@Tainted List<@Tainted String> list) {
    @Untainted TrustedList<@Tainted String> l = (@Untainted TrustedList<@Tainted String>) list;
  }

  void declarationBoundUnsafeTypeArguments(@Tainted List<@Tainted String> list) {
    @Untainted TrustedList<@Untainted String> l =
        // :: warning: [cast.unsafe]
        (@Untainted TrustedList<@Untainted String>) list;
  }
}
