package packageprivatenext.base;

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.dataflow.qual.SideEffectFree;

// A class whose package-private `next()` is not inherited by a subclass in another package; see
// `packageprivatenext.sub.SafeIterator`.
public class PackagePrivateNextBase {
  List<Object> backing = new ArrayList<>();

  @SideEffectFree
  Object next() {
    return backing;
  }
}
