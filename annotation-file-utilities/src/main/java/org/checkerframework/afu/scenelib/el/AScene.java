package org.checkerframework.afu.scenelib.el;

import com.google.common.collect.ImmutableMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.checkerframework.afu.scenelib.io.IndexFileParser;
import org.checkerframework.afu.scenelib.util.coll.VivifyingMap;
import org.checkerframework.checker.modifiability.qual.Growable;
import org.checkerframework.checker.modifiability.qual.Modifiable;

/**
 * An {@code AScene} (annotated scene) represents the annotations on a set of Java classes and
 * packages along with the definitions of some or all of the annotation types used.
 *
 * <p>Each client of the annotation library might wish to use its own representation for certain
 * kinds of annotations instead of a simple name-value map; thus, a layer of abstraction in the
 * storage of annotations was introduced.
 *
 * <p>{@code AScene}s and many {@link AElement}s can contain other {@link AElement}s. When these
 * objects are created, their collections of subelements are empty. In order to associate an
 * annotation with a particular Java element in an {@code AScene}, one must first ensure that an
 * appropriate {@link AElement} exists in the {@code AScene}. To this end, the maps of subelements
 * have a {@code vivify} method. Calling {@code vivify} to access a particular subelement will
 * return the subelement if it already exists; otherwise it will create and then return the
 * subelement. (Compare to vivification in Perl.) For example, the following code will obtain an
 * {@link AMethod} representing {@code Foo.bar} in the {@code AScene} {@code s}, creating it if it
 * did not already exist:
 *
 * <pre>
 * AMethod&lt;A&gt; m = s.classes.getVivify("Foo").methods.getVivify("bar");
 * </pre>
 *
 * <p>Then one can add an annotation to the method:
 *
 * <pre>
 * m.annotationsHere.add(new Annotation(
 *     new AnnotationDef(taintedDef, RetentionPolicy.RUNTIME, true),
 *     new Annotation(taintedDef, Collections.emptyMap())
 * ));
 * </pre>
 */
public class AScene implements Cloneable {
  /** If true, check that the copy constructor works correctly. */
  private static boolean checkClones = true;

  /** This scene's annotated packages; map key is package name. */
  public final @Modifiable VivifyingMap<String, AElement> packages =
      AElement.<String>newVivifyingLHMap_AE();

  /**
   * Contains for each annotation type a set of imports to be added to the source if the annotation
   * is inserted with the "abbreviate" option on.<br>
   * <strong>Key</strong>: fully-qualified name of an annotation. For example, for
   * {@code @com.foo.Bar(x)}, the fully-qualified name is {@code com.foo.Bar}. <br>
   * <strong>Value</strong>: names of packages this annotation needs
   */
  public final @Modifiable Map<String, @Growable Set<String>> imports = new LinkedHashMap<>();

  /** This scene's annotated classes; map key is class name. */
  @SuppressWarnings("modifiability:assignment") // The anonymous subclass's constructor result
  // is the top qualifier, so it does not propagate the backing map's @Modifiable type.
  public final @Modifiable VivifyingMap</*@BinaryName*/ String, AClass> classes =
      new VivifyingMap<>(new LinkedHashMap<>()) {
        @Override
        public AClass createValueFor(String k) {
          return new AClass(k);
        }

        @Override
        public boolean isEmptyValue(AClass v) {
          return v.isEmpty();
        }
      };

  /** Creates a new {@link AScene} with no classes or packages. */
  public AScene() {}

  /**
   * Copy constructor for {@link AScene}.
   *
   * @param scene the scene to make a copy of
   */
  @SuppressWarnings("this-escape")
  public AScene(AScene scene) {
    for (String key : scene.packages.keySet()) {
      AElement val = scene.packages.get(key);
      packages.put(key, val.clone());
    }
    for (String key : scene.imports.keySet()) {
      // copy could in principle have different Set implementation
      Set<String> value = scene.imports.get(key);
      Set<String> copy = new LinkedHashSet<>();
      copy.addAll(value);
      imports.put(key, copy);
    }
    for (String key : scene.classes.keySet()) {
      AClass clazz = scene.classes.get(key);
      classes.put(key, clazz.clone());
    }
    if (checkClones) {
      checkClone(this, scene);
    }
  }

  @Override
  public AScene clone() {
    return new AScene(this);
  }

  /**
   * Returns true if this {@link AScene} equals {@code o}; the commentary and the cautionary remarks
   * on {@link AElement#equals(Object)} also apply to {@link AScene#equals(Object)}.
   */
  @Override
  public boolean equals(Object o) {
    return o instanceof AScene scene && scene.equals(this);
  }

  /**
   * Returns true if this {@link AScene} equals {@code o}; a slightly faster variant of {@link
   * #equals(Object)} for when the argument is statically known to be another nonnull {@link
   * AScene}.
   */
  public boolean equals(AScene o) {
    return o.classes.equals(classes) && o.packages.equals(packages);
  }

  @Override
  public int hashCode() {
    return Objects.hash(classes, packages);
  }

  /**
   * Returns the classes in this scene, represented as AClass objects.
   *
   * @return an immutable map from binary names to AClass objects
   */
  public Map</*@BinaryName*/ String, AClass> getClasses() {
    return ImmutableMap.copyOf(classes);
  }

  /** Returns true if this {@link AScene} is empty. */
  public boolean isEmpty() {
    return classes.isEmpty() && packages.isEmpty();
  }

  /** Removes empty subelements of this {@link AScene} depth-first. */
  public void prune() {
    classes.prune();
    packages.prune();
  }

  /** Returns a string representation. */
  public String unparse() {
    StringBuilder sb = new StringBuilder();
    sb.append("packages:\n");
    for (Map.Entry<String, AElement> entry : packages.entrySet()) {
      sb.append("  " + entry.getKey());
      sb.append(" => ");
      sb.append(entry.getValue());
      sb.append("\n");
    }
    sb.append("classes:\n");
    for (Map.Entry<String, AClass> entry : classes.entrySet()) {
      sb.append("  ");
      sb.append(entry.getKey());
      sb.append(" => ");
      sb.append("\n");
      sb.append(entry.getValue().unparse("    "));
    }
    return sb.toString();
  }

  @Override
  public String toString() {
    return unparse();
  }

  /**
   * Checks that the arguments are clones of one another.
   *
   * <p>Throws an exception if the arguments 1) are the same reference; 2) are not equal() in both
   * directions; or 3) contain corresponding elements that meet either of the preceding two
   * conditions.
   *
   * @param s0 the first AScene to compare
   * @param s1 the second AScene to compare
   */
  @SuppressWarnings({"this-escape"})
  public static void checkClone(AScene s0, AScene s1) {
    checkCloneNotReferenceEqual(s0, s1);
    s0.prune();
    s1.prune();
    checkCloneMap(s0.packages, s1.packages);
    checkCloneMap(s0.classes, s1.classes);
  }

  /**
   * Throws an exception if the two arguments are references to the same object.
   *
   * @param o0 the first object to compare
   * @param o1 the second object to compare
   */
  @SuppressWarnings("interning:not.interned") // reference equality check
  private static void checkCloneNotReferenceEqual(Object o0, Object o1) {
    if (o0 == null || o1 == null) {
      throw new RuntimeException("clone check failed, null value: " + o0 + ", " + o1);
    }
    if (o0 == o1) {
      throw new RuntimeException(
          "clone check failed, reference equality: " + o0 + " [" + o0.getClass() + "]");
    }
  }

  /**
   * Throws an exception if the two strings are not equal.
   *
   * @param s0 the first string to compare
   * @param s1 the second string to compare
   */
  @SuppressWarnings("interning:not.interned") // equality-checking method
  private static void checkStringsEqual(String s0, String s1) {
    if (s0 == s1) {
      return;
    }
    if (s0 == null || s1 == null || !s0.equals(s1)) {
      throw new RuntimeException("Nonequal strings: " + s0 + ", " + s1);
    }
  }

  /**
   * Throws an exception if the two descriptions are not equal. Each description is a String or an
   * ASTPath.
   *
   * @param o0 the first description to compare
   * @param o1 the second description to compare
   */
  @SuppressWarnings("interning:not.interned") // equality-checking method
  private static void checkDescriptionsEqual(Object o0, Object o1) {
    if (o0 == o1) {
      return;
    }
    if (o0 == null || o1 == null) {
      throw new RuntimeException("Nonequal descriptions: " + o0 + ", " + o1);
    }
    if (!o0.equals(o1)) {
      throw new RuntimeException("Nonequal descriptions: " + o0 + ", " + o1);
    }
  }

  /**
   * Throws an exception if m0 == m1 or !m0.equals(m1). (See {@link #checkClone(AScene, AScene)} for
   * explanation.)
   *
   * @param <K> the type of map keys
   * @param <V> the type of map values
   * @param m0 the first map to compare
   * @param m1 the second map to compare
   */
  public static <K, V extends AElement> void checkCloneMap(
      VivifyingMap<K, V> m0, VivifyingMap<K, V> m1) {
    checkCloneNotReferenceEqual(m0, m1);
    // This does not require that the key sets are identical, because m0 and m1 are vivifying maps.
    Set<K> keys = new LinkedHashSet<>();
    keys.addAll(m0.keySet());
    keys.addAll(m1.keySet());
    for (K k : keys) {
      checkCloneAElement(m0.get(k), m1.get(k));
    }
  }

  /**
   * Throws an exception if e0 == e1 or !e0.equals(e1). (See {@link #checkClone(AScene, AScene)} for
   * explanation.)
   *
   * @param e0 the first element to compare
   * @param e1 the second element to compare
   */
  private static void checkCloneAElement(AElement e0, AElement e1) {
    checkCloneNotReferenceEqual(e0, e1);
    e0.accept(checkVisitor, e1);
  }

  /**
   * Throws an exception if the two sets are not equal.
   *
   * @param <T> the type of elements of the sets
   * @param s0 a set
   * @param s1 a set
   */
  private static <T> void checkCloneSet(Set<T> s0, Set<T> s1) {
    checkCloneNotReferenceEqual(s0, s1);
    if (!s0.equals(s1)) {
      throw new RuntimeException("clone check failed, different sets: " + s0 + ", " + s1);
    }
  }

  /**
   * Throws an exception on visit if el == arg or !el.equals(arg). (See {@link #checkClone(AScene,
   * AScene)} for explanation.)
   */
  private static ElementVisitor<Void, AElement> checkVisitor =
      new ElementVisitor<>() {
        @Override
        public Void visitAnnotationDef(AnnotationDef el, AElement arg) {
          return null;
        }

        @Override
        public Void visitBlock(ABlock el, AElement arg) {
          ABlock b = (ABlock) arg;
          checkCloneMap(el.locals, b.locals);
          return null;
        }

        @Override
        public Void visitClass(AClass el, AElement arg) {
          AClass c = (AClass) arg;
          checkCloneMap(el.bounds, c.bounds);
          checkCloneMap(el.extendsImplements, c.extendsImplements);
          checkCloneMap(el.fieldInits, c.fieldInits);
          checkCloneMap(el.fields, c.fields);
          checkCloneMap(el.instanceInits, c.instanceInits);
          checkCloneMap(el.methods, c.methods);
          checkCloneMap(el.staticInits, c.staticInits);
          return visitDeclaration(el, arg);
        }

        @Override
        public Void visitDeclaration(ADeclaration el, AElement arg) {
          ADeclaration d = (ADeclaration) arg;
          checkCloneMap(el.insertAnnotations, d.insertAnnotations);
          checkCloneMap(el.insertTypecasts, d.insertTypecasts);
          visitElement(el, arg);
          return null;
        }

        @Override
        public Void visitExpression(AExpression el, AElement arg) {
          if (el == null && arg == null) {
            return null;
          }
          AExpression e = (AExpression) arg;
          checkStringsEqual(el.id, e.id);
          checkCloneMap(el.calls, e.calls);
          checkCloneMap(el.funs, e.funs);
          checkCloneMap(el.instanceofs, e.instanceofs);
          checkCloneMap(el.news, e.news);
          checkCloneMap(el.refs, e.refs);
          checkCloneMap(el.typecasts, e.typecasts);
          visitElement(el, arg);
          return null;
        }

        @Override
        public Void visitField(AField el, AElement arg) {
          AField f = (AField) arg;
          visitExpression(el.init, f.init);
          visitDeclaration(el, arg);
          return null;
        }

        @Override
        public Void visitMethod(AMethod el, AElement arg) {
          AMethod m = (AMethod) arg;
          checkStringsEqual(el.methodSignature, m.methodSignature);
          checkCloneMap(el.bounds, m.bounds);
          visitTypeElement(el.returnType, m.returnType);
          visitField(el.receiver, m.receiver);
          checkCloneMap(el.parameters, m.parameters);
          checkCloneMap(el.throwsException, m.throwsException);
          checkCloneMap(el.preconditions, m.preconditions);
          checkCloneMap(el.postconditions, m.postconditions);
          visitBlock(el.body, m.body);
          return null;
        }

        @Override
        public Void visitTypeElement(ATypeElement el, AElement arg) {
          if (el == null && arg == null) {
            return null;
          }
          ATypeElement t = (ATypeElement) arg;
          checkDescriptionsEqual(el.description, t.description);
          checkCloneMap(el.innerTypes, t.innerTypes);
          return null;
        }

        @Override
        public Void visitTypeElementWithType(ATypeElementWithType el, AElement arg) {
          ATypeElementWithType t = (ATypeElementWithType) arg;
          checkCloneNotReferenceEqual(el.getType(), t.getType());
          visitTypeElement(el, arg);
          return null;
        }

        @Override
        public Void visitElement(AElement el, AElement arg) {
          checkDescriptionsEqual(el.description, arg.description);
          checkCloneSet(el.tlAnnotationsHere, arg.tlAnnotationsHere);
          visitTypeElement(el.type, arg.type);
          return null;
        }
      };

  /**
   * Temporary main for easy testing on JAIFs.
   *
   * @param args command-line arguments
   */
  public static void main(String[] args) {
    int status = 0;
    checkClones = true;

    for (String arg : args) {
      AScene s0 = new AScene();
      System.out.print(arg + ": ");
      try {
        IndexFileParser.parseFile(arg, s0);
        @SuppressWarnings({
          "UnusedVariable",
          "PMD.UnusedLocalVariable"
        }) // testing that clone() does not throw an exception
        AScene ignore = s0.clone();
        System.out.println("ok");
      } catch (Throwable e) {
        status = 1;
        System.out.println("failed");
        e.printStackTrace();
      }
    }
    System.exit(status);
  }
}
