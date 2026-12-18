// Storing a new object into a field that the annotation covers, or passing a pre-existing
// collection
// to the constructor of a new collection, does not prevent the method from modifying the new
// object.

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class FreshObjectPublishedOrCopied {

  static class Cell {
    int val;

    @SideEffectFree
    Cell() {}
  }

  // `ListWrapper` stores its constructor's argument.
  static class ListWrapper extends ArrayList<String> {
    private static final long serialVersionUID = 1L;

    final List<String> wrapped;

    @SideEffectFree
    ListWrapper(List<String> wrapped) {
      this.wrapped = wrapped;
    }

    @SideEffectsOnly("this")
    void addToWrapped() {
      wrapped.add("x");
    }
  }

  List<String> list;

  Cell cell;

  Cell[] cells;

  Cell[] otherCells;

  @SideEffectsOnly("#1")
  static void modifyFirstElement(Cell[] a) {
    a[0].val = 1;
  }

  @SideEffectsOnly("this")
  void fillAfterPublishing() {
    List<String> l = new ArrayList<>();
    this.list = l;
    l.add("a");
  }

  @SideEffectsOnly("this")
  void fillAliasAfterPublishing() {
    List<String> l = new ArrayList<>();
    List<String> alias = l;
    this.list = l;
    alias.add("a");
  }

  // Storing a parameter into another field of `this` does not change the published list.
  @SideEffectsOnly("this")
  void publishBesideParameter(Cell p) {
    List<String> l = new ArrayList<>();
    this.list = l;
    this.cell = p;
    l.add("a");
  }

  @SideEffectsOnly("this")
  FreshObjectPublishedOrCopied(Cell p) {
    List<String> l = new ArrayList<>();
    list = l;
    cell = p;
    l.add("a");
  }

  // The value that is stored through the published location is new.
  @SideEffectsOnly("this")
  void storeNewObjectThroughPublishedLocation() {
    Cell[] a = {new Cell()};
    this.cells = a;
    this.cells[0] = new Cell();
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void storeParameterThroughPublishedLocation(Cell p) {
    Cell[] a = {new Cell()};
    this.cells = a;
    this.cells[0] = p;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  // `other` holds the published array.
  @SideEffectsOnly("this")
  void storeParameterThroughAliasOfPublishedLocation(Cell p) {
    Cell[] a = {new Cell()};
    this.cells = a;
    Cell[] other = this.cells;
    other[0] = p;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void copyCollection(Collection<String> c) {
    List<String> l = new ArrayList<>(c);
    l.add("x");
  }

  @SideEffectsOnly("this")
  void copyMap(Map<String, Cell> m, Cell p) {
    // The annotated JDK does not annotate this constructor.
    // :: error: (purity.unknown.sideeffectsonly)
    Map<String, Cell> copy = new HashMap<>(m);
    copy.put("x", p);
  }

  // The modified object is the result of a method call, which might be any object.  (It is in fact
  // an element of the original, but the aliasing that a constructor or method creates between its
  // arguments and the objects that it returns or stores is not considered.)
  @SideEffectsOnly("this")
  void modifyElementOfCopy(List<Cell> c) {
    List<Cell> l = new ArrayList<>(c);
    // :: error: (purity.incorrect.sideeffectsonly)
    l.get(0).val = 1;
  }

  // A constructor other than that of a JDK collection might store its argument.
  @SideEffectsOnly("this")
  void wrapList(List<String> c) {
    ListWrapper w = new ListWrapper(c);
    // :: error: (purity.incorrect.sideeffectsonly)
    w.addToWrapped();
  }
}
