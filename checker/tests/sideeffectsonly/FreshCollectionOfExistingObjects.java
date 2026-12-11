// Storing pre-existing objects into a collection or builder that the method being checked created
// modifies only the new collection or builder, not the stored objects.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class FreshCollectionOfExistingObjects {

  static class Node {
    int val;
  }

  List<Node> nodes;
  Node x;

  @SideEffectsOnly("this")
  List<Node> collect(Node p, Node q) {
    List<Node> r = new ArrayList<>();
    r.add(p);
    r.add(q);
    return r;
  }

  @SideEffectsOnly("this")
  List<Node> copy() {
    List<Node> result = new ArrayList<>();
    for (Node n : this.nodes) {
      result.add(n);
    }
    return result;
  }

  @SideEffectsOnly("this")
  List<Node> repeat(int count) {
    List<Node> tmp = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      tmp.add(this.x);
    }
    return tmp;
  }

  // Modifying a pre-existing object that was stored into the new collection is a side effect.
  @SideEffectsOnly("this")
  void modifiesStoredObject(Node p) {
    List<Node> r = new ArrayList<>();
    r.add(p);
    r.add(p);
    // :: error: (purity.incorrect.sideeffectsonly)
    r.get(0).val = 1;
  }
}
