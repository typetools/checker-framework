package packageprivatebox.base;

import org.checkerframework.dataflow.qual.Pure;

// Like `PackagePrivateBoxBase`, but `box()` is concrete; see
// `packageprivatebox.sub.ConcreteSubBox`.
public class ConcretePackagePrivateBoxBase extends PackagePrivateBoxBase {
  Wide baseBox = new Wide();

  @Override
  @Pure
  Wide box() {
    return baseBox;
  }
}
