package packageprivatebox.sub;

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import packageprivatebox.base.PackagePrivateBoxBase.Wide;

interface HasBox {
  @Pure
  Wide box();

  @SideEffectsOnly("this.box()")
  void clearBox();

  @SideEffectsOnly("this.box().inner()")
  void clearInner();
}
