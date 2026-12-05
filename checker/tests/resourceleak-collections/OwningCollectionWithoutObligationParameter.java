// An @OwningCollectionWithoutObligation parameter takes ownership of a collection with no
// obligation.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class OwningCollectionWithoutObligationParameter {

  static List<Resource> passThrough(@OwningCollectionWithoutObligation List<Resource> l) {
    return l;
  }

  static void fill(@OwningCollectionWithoutObligation List<Resource> l) {
    // :: error: unfulfilled.collection.obligations
    l.add(new Resource());
  }

  // After the call, `e` no longer owns the list, so it cannot drop the resource added to `alias`.
  void callerLosesOwnership() {
    List<Resource> e = new ArrayList<>();
    List<Resource> alias = passThrough(e);
    alias.add(new Resource());
    // :: error: method.invocation
    e.clear();
    for (Resource r : alias) {
      r.close();
      r.flush();
    }
  }

  // The annotation is permitted on a parameter whose type is written with its package name.
  static void qualifiedType(java.util.@OwningCollectionWithoutObligation List<Resource> l) {}

  // The annotation is allowed only on a parameter or receiver, not inside a parameter's type.
  // :: error: (illegal.type.annotation) :: error: (type.argument)
  static void typeArgument(List<java.util.@OwningCollectionWithoutObligation List<Resource>> l) {}

  // The annotation is allowed only on a parameter or receiver, not inside a parameter's type.
  // :: error: illegal.type.annotation
  static void wildcardBound(List<? extends @OwningCollectionWithoutObligation List<Resource>> l) {}

  void local() {
    // :: error: illegal.type.annotation
    @OwningCollectionWithoutObligation List<Resource> l = new ArrayList<>();
  }
}
