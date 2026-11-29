// Tests of the policy for calls to @CreatesCollectionObligation methods:
//  - an owning receiver that an argument reassigns to a borrowed collection is still owning,
//    because Java evaluates the receiver before the arguments;
//  - a cast null literal is non-owning, like an uncast one;
//  - an implicit receiver, as in `add(r)` within a collection subclass, is checked like an
//    explicit `this.add(r)`.

import java.util.ArrayList;
import java.util.List;

class CollectionMutatorPolicyReviewFixes {

  void ownedReceiverReassignedToBorrowed(List<Resource> borrowed) {
    List<Resource> x = new ArrayList<>();
    // The call inserts into the owning collection that `x` referred to before the reassignment,
    // not into `borrowed`, so it is legal.  That collection is then leaked, and the inserted
    // resource with it.  The checker reports the resource rather than the collection, because it
    // tracks the receiver through `x`, which refers to `borrowed` by the time of the call.
    // :: error: required.method.not.called
    x.add((x = borrowed).size(), new Resource());
  }

  void insertNull(List<Resource> borrowed) {
    borrowed.add(null);
    borrowed.add((Resource) null);
    borrowed.add(((Resource) null));
  }

  static class ResourceList extends ArrayList<Resource> {
    void addExplicit() {
      // :: error: illegal.collection.mutator.owning.insert.into.notowning
      // :: error: required.method.not.called
      this.add(new Resource());
    }

    void addImplicit() {
      // :: error: illegal.collection.mutator.owning.insert.into.notowning
      // :: error: required.method.not.called
      add(new Resource());
    }

    void addNullImplicit() {
      add(null);
    }
  }
}
