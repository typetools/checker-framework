// Tests of the policy for calls to @CreatesCollectionObligation methods:
//  - the checker reports a call whose argument reassigns the receiver variable, because Java
//    evaluates the receiver before the arguments, so the call inserts into a collection that
//    the checker no longer tracks;
//  - a cast null literal is non-owning, like an uncast one;
//  - an implicit receiver, as in `add(r)` within a collection subclass, is checked like an
//    explicit `this.add(r)`.

import java.util.ArrayList;
import java.util.List;

class CollectionMutatorPolicyReviewFixes {

  void ownedReceiverReassignedToBorrowed(List<Resource> borrowed) {
    List<Resource> x = new ArrayList<>();
    // The call inserts into the owning collection that `x` referred to before the reassignment,
    // not into `borrowed`.  That collection is then leaked, and the inserted resource with it.
    // :: error: collection.mutator.receiver.reassigned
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
