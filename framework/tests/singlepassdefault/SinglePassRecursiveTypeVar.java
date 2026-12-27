// Tests a local variable whose type is a recursive type variable, to which defaults apply because
// local type variables are defaulted when flow-sensitive refinement is enabled.
//
// The precedence list for the local variable `x` is
//     [ @SuperQual EXCEPTION_PARAMETER, @SuperQual RETURN, @SuperQual UPPER_BOUND ]
//         ++  [ @SubQual LOCAL_VARIABLE ]  ++  ...
// The method-level defaults for EXCEPTION_PARAMETER and RETURN make the checked code defaults for
// those locations redundant.  Therefore, no default that annotates a node other than the one being
// visited follows UPPER_BOUND, and only the recursive type variable requires one traversal per
// default.
//
// The type of `x` is the type variable T, and T's upper bound Comparable<T> contains the very same
// T node.  (That is true because T is a type parameter of the class.  If T were a type parameter
// of the method, then the upper bound would contain a different node for T.)  When the type is
// traversed once per default, the UPPER_BOUND traversal reaches T inside its own upper bound and
// annotates it @SuperQual before the LOCAL_VARIABLE traversal runs.  So x's declared type is
// @SuperQual T, and the assignment below type-checks.  Applying all the defaults in one traversal
// would instead apply @SubQual LOCAL_VARIABLE to T first, and the assignment would not type-check.

import org.checkerframework.framework.qual.DefaultQualifier;
import org.checkerframework.framework.qual.TypeUseLocation;
import org.checkerframework.framework.testchecker.util.SubQual;
import org.checkerframework.framework.testchecker.util.SuperQual;

@DefaultQualifier(value = SubQual.class, locations = TypeUseLocation.LOCAL_VARIABLE)
public class SinglePassRecursiveTypeVar<T extends Comparable<T>> {

  @DefaultQualifier(
      value = SuperQual.class,
      locations = {
        TypeUseLocation.EXCEPTION_PARAMETER,
        TypeUseLocation.RETURN,
        TypeUseLocation.UPPER_BOUND
      })
  void use(T p) {
    T x = p;
  }
}
