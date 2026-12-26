// Test the Modifiability Checker's annotations for `Properties` and `ElementFilter` in the
// annotated JDK, and its stub-file annotations for plume-util and hashmap-util.

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.ModuleElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.util.ElementFilter;
import org.checkerframework.checker.modifiability.qual.IteratorPolyMod;
import org.checkerframework.checker.modifiability.qual.Modifiable;
import org.checkerframework.checker.modifiability.qual.Shrinkable;
import org.checkerframework.checker.modifiability.qual.Unmodifiable;
import org.plumelib.util.ArrayMap;
import org.plumelib.util.ArraySet;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.IdentityArraySet;
import org.plumelib.util.MapsP;
import org.plumelib.util.WeakIdentityHashMap;

public class LibraryModifiableTest {

  void properties(Properties defaults) {
    @Modifiable Properties p1 = new Properties();
    p1.setProperty("key", "value");
    @Modifiable Properties p2 = new Properties(10);
    p2.put("key", "value");
    @Modifiable Properties p3 = new Properties(defaults);
    p3.remove("key");
  }

  void elementFilter(List<? extends Element> elementList, Set<? extends Element> elementSet) {
    @Modifiable List<ExecutableElement> methods = ElementFilter.methodsIn(elementList);
    methods.remove(0);
    @Modifiable Set<VariableElement> fields = ElementFilter.fieldsIn(elementSet);
    fields.clear();
    @Modifiable Set<RecordComponentElement> components = ElementFilter.recordComponentsIn(elementSet);
    components.clear();
    @Modifiable List<ModuleElement> modules = ElementFilter.modulesIn(elementList);
    modules.remove(0);
  }

  void elementFilterDirectives(List<? extends ModuleElement.Directive> directives) {
    @Modifiable List<ModuleElement.ExportsDirective> exports = ElementFilter.exportsIn(directives);
    exports.remove(0);
    @Modifiable List<ModuleElement.UsesDirective> uses = ElementFilter.usesIn(directives);
    uses.remove(0);
  }

  void elementFilterIterator(
      List<? extends Element> elementList, Set<? extends Element> elementSet) {
    List<ExecutableElement> methods = ElementFilter.methodsIn(elementList);
    @Shrinkable Iterator<ExecutableElement> methodsIterator = methods.iterator();
    methodsIterator.remove();
    Set<VariableElement> fields = ElementFilter.fieldsIn(elementSet);
    @Shrinkable Iterator<VariableElement> fieldsIterator = fields.iterator();
    fieldsIterator.remove();
  }

  void plumeUtil(List<String> strings) {
    @Modifiable Map<String, String> m1 = new ArrayMap<>();
    m1.put("key", "value");
    @Modifiable Map<String, String> m2 = ArrayMap.newArrayMapOrHashMap(4);
    m2.put("key", "value");
    @Modifiable Set<String> s1 = new ArraySet<>(strings);
    s1.add("element");
    @Modifiable Set<String> s2 = ArraySet.newArraySetOrHashSet(4);
    s2.add("element");
    @Modifiable Set<String> s3 = new IdentityArraySet<>();
    s3.add("element");
    @Modifiable List<String> l1 = CollectionsP.concatenate(strings, strings);
    l1.add("element");
    @Modifiable Map<String, String> lru = MapsP.createLruCache(4);
    lru.put("key", "value");
    @Modifiable Map<String, String> weak = new WeakIdentityHashMap<>();
    weak.put("key", "value");
    @Modifiable Map<String, String> m3 = ArrayMap.newArrayMapOrLinkedHashMap(4);
    m3.put("key", "value");
    @Modifiable Set<String> s4 = ArraySet.newArraySetOrLinkedHashSet(strings);
    s4.add("element");
    @Modifiable List<Integer> l2 = CollectionsP.mapList(String::length, strings);
    l2.add(0);
    @Modifiable List<String> l3 = CollectionsP.listUnion(strings, strings);
    l3.add("element");
  }

  void plumeUtilIterator(List<String> strings) {
    Set<String> s1 = new ArraySet<>();
    @Shrinkable Iterator<String> it1 = s1.iterator();
    it1.remove();
    Set<String> s2 = new IdentityArraySet<>(strings);
    @Shrinkable Iterator<String> it2 = s2.iterator();
    it2.remove();
    Set<String> s3 = ArraySet.newArraySetOrHashSet(4);
    @Shrinkable Iterator<String> it3 = s3.iterator();
    it3.remove();
    List<String> l1 = CollectionsP.concatenate(strings, strings);
    @Shrinkable Iterator<String> it4 = l1.iterator();
    it4.remove();
  }

  void withoutDuplicates(
      @Modifiable @IteratorPolyMod ArrayList<String> modifiable,
      @Unmodifiable List<String> unmodifiable) {
    @Modifiable List<String> l1 = CollectionsP.withoutDuplicates(modifiable);
    l1.add("element");
    // :: error: [assignment]
    @Modifiable List<String> l2 = CollectionsP.withoutDuplicates(unmodifiable);
    @Modifiable List<String> l3 = CollectionsP.withoutDuplicatesComparable(modifiable);
    l3.add("element");
    // :: error: [assignment]
    @Modifiable List<String> l4 = CollectionsP.withoutDuplicatesComparable(unmodifiable);
  }

  void withoutDuplicatesSorted(
      @Modifiable @IteratorPolyMod ArrayList<String> modifiable,
      @Unmodifiable List<String> unmodifiable) {
    @Modifiable List<String> l1 = CollectionsP.withoutDuplicatesSorted(modifiable);
    l1.add("element");
    // :: error: [assignment]
    @Modifiable List<String> l2 = CollectionsP.withoutDuplicatesSorted(unmodifiable);
    // The result might be a new ArrayList, so it might be modifiable.
    // :: error: [assignment]
    @Unmodifiable List<String> l3 = CollectionsP.withoutDuplicatesSorted(unmodifiable);
  }
}
