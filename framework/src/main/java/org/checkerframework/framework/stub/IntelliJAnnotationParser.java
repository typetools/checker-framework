package org.checkerframework.framework.stub;

import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.Target;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.signature.qual.CanonicalName;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.source.SourceChecker;
import org.checkerframework.framework.stub.AnnotationFileParser.AnnotationFileAnnotations;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.plumelib.util.ArraySet;
import org.plumelib.util.StringsP;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Parser for IntelliJ IDEA external annotations format ({@code annotations.xml}).
 *
 * <p>IntelliJ stores "external" annotations in XML files named {@code annotations.xml} located in
 * directory trees mirroring package names.
 */
public final class IntelliJAnnotationParser {

  /** Do not instantiate. */
  private IntelliJAnnotationParser() {
    throw new AssertionError("Do not instantiate");
  }

  /**
   * Parses an IntelliJ {@code annotations.xml} stream and populates {@code annotationFileAnnos}.
   *
   * @param filename the name or path of the file (for diagnostic reporting)
   * @param inputStream the input stream of the annotations.xml file
   * @param atypeFactory the type factory
   * @param processingEnv the processing environment
   * @param annotationFileAnnos the annotation storage to populate
   * @param parseJdkClass a procedure that parses the annotated JDK's file for the outermost class
   *     that encloses its argument into {@code annotationFileAnnos}, if that file exists and has
   *     not been parsed
   */
  public static void parseAnnotationsXml(
      String filename,
      InputStream inputStream,
      AnnotatedTypeFactory atypeFactory,
      ProcessingEnvironment processingEnv,
      AnnotationFileAnnotations annotationFileAnnos,
      Consumer<TypeElement> parseJdkClass) {
    SourceChecker checker = atypeFactory.getChecker();
    Document doc;
    try {
      DocumentBuilderFactory dbFactory = DocumentBuilderFactory.newInstance();
      try {
        dbFactory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      } catch (Exception ignored) {
        // Feature unsupported by specific parser
      }
      try {
        dbFactory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      } catch (Exception ignored) {
        // Feature unsupported by specific parser
      }
      try {
        dbFactory.setFeature("http://xml.org/sax/features/external-general-entities", false);
      } catch (Exception ignored) {
        // Feature unsupported by specific parser
      }
      try {
        dbFactory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      } catch (Exception ignored) {
        // Feature unsupported by specific parser
      }
      try {
        dbFactory.setFeature(
            "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
      } catch (Exception ignored) {
        // Feature unsupported by specific parser
      }
      dbFactory.setXIncludeAware(false);
      dbFactory.setExpandEntityReferences(false);
      DocumentBuilder dBuilder = dbFactory.newDocumentBuilder();
      doc = dBuilder.parse(inputStream);
      doc.getDocumentElement().normalize();
    } catch (IOException e) {
      // The file exists but could not be read, so all of its annotations would be lost.
      checker.messageOnce(
          Diagnostic.Kind.ERROR,
          String.format("Could not read annotations XML %s: %s", filename, e.getMessage()));
      return;
    } catch (ParserConfigurationException | SAXException e) {
      checker.messageOnce(
          Diagnostic.Kind.WARNING,
          String.format("Could not parse annotations XML %s: %s", filename, e.getMessage()));
      return;
    }

    NodeList itemNodes = doc.getElementsByTagName("item");
    for (int i = 0; i < itemNodes.getLength(); i++) {
      Node node = itemNodes.item(i);
      if (node instanceof org.w3c.dom.Element itemElement) {
        String itemName = itemElement.getAttribute("name");
        if (itemName == null || itemName.trim().isEmpty()) {
          continue;
        }

        try {
          List<AnnotationMirror> annotations =
              parseItemAnnotations(itemElement, atypeFactory, processingEnv, filename);
          if (!annotations.isEmpty()) {
            applyAnnotationsToElement(
                itemName.trim(),
                annotations,
                atypeFactory,
                processingEnv,
                annotationFileAnnos,
                parseJdkClass,
                filename);
          }
        } catch (BugInCF e) {
          throw e;
        } catch (Exception e) {
          checker.messageOnce(
              Diagnostic.Kind.WARNING,
              String.format(
                  "Could not apply annotation item '%s' in %s: %s",
                  itemName.trim(), filename, e.getMessage()));
        }
      }
    }
  }

  /**
   * Issues a warning about a missing element, unless the -AstubNoWarnIfNotFound option is set.
   *
   * <p>An IntelliJ annotation file is always supplied on the command line, so this warns by
   * default, as {@link AnnotationFileParser} does for a command-line file.
   *
   * <p>Every checker of a compound checker reads the annotation file, so this and the other
   * diagnostics about the file's contents are issued only once.
   *
   * @param checker the source checker
   * @param message the warning message
   */
  private static void warnNotFound(SourceChecker checker, String message) {
    if (!checker.hasOption("stubNoWarnIfNotFound")) {
      Diagnostic.Kind kind =
          checker.hasOption("stubWarnNote") ? Diagnostic.Kind.NOTE : Diagnostic.Kind.WARNING;
      checker.messageOnce(kind, message);
    }
  }

  /**
   * Issues a warning about a class that the annotation file mentions but that does not exist,
   * unless the -AstubNoWarnIfNotFound or -AstubWarnIfNotFoundIgnoresClasses option is set.
   *
   * @param checker the source checker
   * @param message the warning message
   */
  private static void warnClassNotFound(SourceChecker checker, String message) {
    if (!checker.hasOption("stubWarnIfNotFoundIgnoresClasses")) {
      warnNotFound(checker, message);
    }
  }

  /**
   * Returns true if {@code atypeFactory}'s checker should warn that an annotation name that is not
   * on the classpath is unknown. That is the case if the checker is an ultimate parent checker (see
   * {@link BaseTypeChecker#getUltimateParentChecker}) and neither it nor any of its subcheckers
   * treats the name as an alias (see {@link AnnotatedTypeFactory#isAliasName}).
   *
   * <p>Every checker of a compound checker reads the annotation file, but an alias such as {@code
   * androidx.annotation.NonNull} is typically known to only one of them, such as the Nullness
   * Checker's subchecker that does not check initialization. A subchecker cannot consult the
   * factories of the checkers that depend on it, because those factories are created after the
   * subchecker's factory has read the annotation file. So a subchecker never warns, and the
   * ultimate parent checker, whose factory is created last, warns once for the whole compound
   * checker.
   *
   * @param annoName the fully-qualified name of an annotation that is not on the classpath and that
   *     {@code atypeFactory} does not treat as an alias
   * @param atypeFactory a type factory that is reading an annotation file
   * @return true if {@code atypeFactory}'s checker should warn that {@code annoName} is unknown
   */
  @SuppressWarnings("interning:not.interned") // checkers are compared by identity
  private static boolean isUnknownToCompoundChecker(
      String annoName, AnnotatedTypeFactory atypeFactory) {
    BaseTypeChecker checker = atypeFactory.getChecker();
    if (checker.getUltimateParentChecker() != checker) {
      return false;
    }
    // The outermost checker's getSubcheckers() returns every checker that runs, even if the
    // outermost checker is an aggregate checker, of which `checker` is one part.
    SourceChecker outermost = checker;
    for (SourceChecker parent = checker.getParentChecker();
        parent != null;
        parent = parent.getParentChecker()) {
      outermost = parent;
    }
    for (SourceChecker subchecker : outermost.getSubcheckers()) {
      if (subchecker instanceof BaseTypeChecker baseTypeSubchecker
          && baseTypeSubchecker != checker
          && baseTypeSubchecker.getUltimateParentChecker() == checker
          && baseTypeSubchecker.getVisitor() != null
          && baseTypeSubchecker.getTypeFactory().isAliasName(annoName)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Parses the {@code <annotation>} children of an {@code <item>} element.
   *
   * @param itemElement the XML item element containing annotation child tags
   * @param atypeFactory the type factory
   * @param processingEnv the processing environment
   * @param filename the name or path of the file (for diagnostic reporting)
   * @return a list of parsed and canonicalized {@link AnnotationMirror}s
   */
  private static List<AnnotationMirror> parseItemAnnotations(
      org.w3c.dom.Element itemElement,
      AnnotatedTypeFactory atypeFactory,
      ProcessingEnvironment processingEnv,
      String filename) {
    List<AnnotationMirror> result = new ArrayList<>();
    Elements elements = processingEnv.getElementUtils();
    String context =
        String.format("item '%s' in %s", itemElement.getAttribute("name").trim(), filename);

    for (org.w3c.dom.Element annoElement : childElements(itemElement, "annotation")) {
      String annoName = annoElement.getAttribute("name");
      if (annoName == null || annoName.trim().isEmpty()) {
        continue;
      }
      annoName = annoName.trim();

      // IntelliJ IDEA writes a typePath attribute, such as typePath="/[]", for an annotation on a
      // type within the item's type, such as an array's component type or a type argument.  This
      // parser does not support type paths, so it ignores such an annotation rather than apply it
      // to the item's own type.  It warns only if the checker supports the annotation.
      String typePath = annoElement.getAttribute("typePath").trim();
      if (!typePath.isEmpty()) {
        if (atypeFactory.isAliasName(annoName) || atypeFactory.isSupportedQualifier(annoName)) {
          atypeFactory
              .getChecker()
              .messageOnce(
                  Diagnostic.Kind.WARNING,
                  String.format(
                      "Ignoring annotation @%s on %s: type paths, such as typePath=\"%s\", are not"
                          + " supported",
                      annoName, context, typePath));
        }
        continue;
      }

      // The annotation might be an alias that is identified by name, such as
      // org.jetbrains.annotations.NotNull.  Its canonical annotation does not depend on the alias's
      // element values, so the alias is used whatever its element values are, and whether or not
      // the alias is on the classpath.
      AnnotationMirror aliasCanonical = atypeFactory.canonicalAnnotationForAliasName(annoName);
      if (aliasCanonical != null) {
        result.add(aliasCanonical);
        continue;
      }
      TypeElement annoTypeElt = getTypeElement(annoName, elements);
      if (annoTypeElt == null) {
        // The name might be an alias that copies its element values.  This parser cannot construct
        // such an alias, because the alias is not on the classpath, but the name is not unknown.
        if (!atypeFactory.isAliasName(annoName)
            && isUnknownToCompoundChecker(annoName, atypeFactory)) {
          warnNotFound(atypeFactory.getChecker(), "Unknown annotation: " + annoName);
        }
        continue;
      }
      if (annoTypeElt.getKind() != ElementKind.ANNOTATION_TYPE) {
        warnNotFound(atypeFactory.getChecker(), "Not an annotation type: " + annoName);
        continue;
      }

      try {
        AnnotationMirror annoMirror =
            buildAnnotationMirror(
                annoElement, annoTypeElt, processingEnv, atypeFactory.getChecker(), context);
        if (annoMirror != null) {
          AnnotationMirror canonical = atypeFactory.canonicalAnnotation(annoMirror);
          result.add(canonical != null ? canonical : annoMirror);
        }
      } catch (BugInCF e) {
        throw e;
      } catch (Exception e) {
        warnNotFound(
            atypeFactory.getChecker(),
            "Failed to build annotation @" + annoName + ": " + e.getMessage());
      }
    }
    return result;
  }

  /**
   * Returns the children of {@code parent} that are elements with the given tag name. Unlike {@link
   * org.w3c.dom.Element#getElementsByTagName}, this returns only direct children rather than all
   * descendants.
   *
   * @param parent an XML element
   * @param tagName a tag name
   * @return the direct children of {@code parent} whose tag name is {@code tagName}
   */
  private static List<org.w3c.dom.Element> childElements(
      org.w3c.dom.Element parent, String tagName) {
    List<org.w3c.dom.Element> result = new ArrayList<>();
    NodeList children = parent.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node child = children.item(i);
      if (child instanceof org.w3c.dom.Element childElement
          && tagName.equals(childElement.getNodeName())) {
        result.add(childElement);
      }
    }
    return result;
  }

  /**
   * Constructs an {@link AnnotationMirror} from an XML {@code <annotation>} element.
   *
   * <p>If any {@code <val>} child cannot be parsed, or if some element that has no default value is
   * not given a value, this issues a warning and returns null, rather than building an annotation
   * that is missing a mandatory element.
   *
   * @param annoElement the XML element for the annotation
   * @param annoTypeElt the TypeElement corresponding to the annotation
   * @param processingEnv the processing environment
   * @param checker the source checker, for issuing diagnostics
   * @param context a description of the enclosing item, for diagnostics
   * @return the constructed {@link AnnotationMirror}, or null if construction fails
   */
  private static @Nullable AnnotationMirror buildAnnotationMirror(
      org.w3c.dom.Element annoElement,
      TypeElement annoTypeElt,
      ProcessingEnvironment processingEnv,
      SourceChecker checker,
      String context) {
    @SuppressWarnings("signature") // the qualified name of a TypeElement is a canonical name
    @CanonicalName String canonicalName = annoTypeElt.getQualifiedName().toString();

    AnnotationBuilder builder = new AnnotationBuilder(processingEnv, canonicalName);
    Set<String> writtenElements = new ArraySet<>(2); // most annotations have few elements
    for (org.w3c.dom.Element valElem : childElements(annoElement, "val")) {
      if (!valElem.hasAttribute("val")) {
        continue;
      }
      String memberName =
          valElem.hasAttribute("name") ? valElem.getAttribute("name").trim() : "value";
      String rawValStr = valElem.getAttribute("val").trim();
      // As in Java source code, Unicode escapes are translated before the value is tokenized and
      // before other escape sequences are interpreted.
      String valStr = translateUnicodeEscapes(rawValStr);
      String problem =
          valStr == null
              ? String.format("malformed Unicode escape in '%s'", rawValStr)
              : setBuilderValue(builder, memberName, valStr.trim(), annoTypeElt, processingEnv);
      if (problem != null) {
        checker.messageOnce(
            Diagnostic.Kind.WARNING,
            String.format("Ignoring annotation @%s on %s: %s", canonicalName, context, problem));
        return null;
      }
      writtenElements.add(memberName);
    }

    for (ExecutableElement annoElt : ElementFilter.methodsIn(annoTypeElt.getEnclosedElements())) {
      String elementName = annoElt.getSimpleName().toString();
      if (annoElt.getDefaultValue() == null && !writtenElements.contains(elementName)) {
        checker.messageOnce(
            Diagnostic.Kind.WARNING,
            String.format(
                "Ignoring annotation @%s on %s: no value for element '%s', which has no default",
                canonicalName, context, elementName));
        return null;
      }
    }

    // The mirror contains only the values that the annotations.xml file writes, as a mirror of a
    // source-code annotation does.  Consumers resolve the default values of omitted elements.  For
    // example, the Value Checker treats @IntRange(from = 1) on a short as having an upper bound of
    // Short.MAX_VALUE, but only if the mirror has no value for the "to" element.
    return builder.build();
  }

  /**
   * Sets a value on the {@link AnnotationBuilder} based on the expected element type.
   *
   * @param builder the annotation builder
   * @param memberName the name of the annotation element
   * @param valStr the raw string value from the XML
   * @param annoTypeElt the TypeElement of the annotation
   * @param processingEnv the processing environment
   * @return null if the value was set, or a description of the problem if it was not
   */
  private static @Nullable String setBuilderValue(
      AnnotationBuilder builder,
      String memberName,
      String valStr,
      TypeElement annoTypeElt,
      ProcessingEnvironment processingEnv) {
    ExecutableElement memberMethod = null;
    for (ExecutableElement m : ElementFilter.methodsIn(annoTypeElt.getEnclosedElements())) {
      if (m.getSimpleName().contentEquals(memberName)) {
        memberMethod = m;
        break;
      }
    }
    if (memberMethod == null) {
      return String.format("the annotation has no element named '%s'", memberName);
    }

    TypeMirror returnType = memberMethod.getReturnType();
    if (returnType.getKind() == TypeKind.ARRAY) {
      ArrayType at = (ArrayType) returnType;
      TypeMirror compType = at.getComponentType();
      List<String> items = parseArrayLiteral(valStr);
      List<Object> parsedItems = new ArrayList<>(items.size());
      for (String item : items) {
        Object val = parseElementValue(item, compType, processingEnv);
        if (val == null) {
          return String.format(
              "cannot parse '%s' as a value of type %s, for element '%s'",
              item, compType, memberName);
        }
        parsedItems.add(val);
      }
      builder.setValue(memberName, parsedItems);
      return null;
    }

    Object val = parseElementValue(valStr, returnType, processingEnv);
    if (val instanceof Boolean b) {
      builder.setValue(memberName, b);
    } else if (val instanceof Integer i) {
      builder.setValue(memberName, i);
    } else if (val instanceof Long l) {
      builder.setValue(memberName, l);
    } else if (val instanceof Float f) {
      builder.setValue(memberName, f);
    } else if (val instanceof Double d) {
      builder.setValue(memberName, d);
    } else if (val instanceof Short s) {
      builder.setValue(memberName, s);
    } else if (val instanceof Byte b) {
      builder.setValue(memberName, b);
    } else if (val instanceof Character c) {
      builder.setValue(memberName, c);
    } else if (val instanceof String s) {
      builder.setValue(memberName, s);
    } else if (val instanceof VariableElement ve) {
      builder.setValue(memberName, ve);
    } else if (val instanceof TypeMirror tm) {
      builder.setValue(memberName, tm);
    } else {
      return String.format(
          "cannot parse '%s' as a value of type %s, for element '%s'",
          valStr, returnType, memberName);
    }
    return null;
  }

  /**
   * Parses a single element value according to its expected type.
   *
   * @param rawVal the raw value string
   * @param type the expected TypeMirror of the value
   * @param processingEnv the processing environment
   * @return the parsed object or null if it cannot be parsed
   */
  private static @Nullable Object parseElementValue(
      String rawVal, TypeMirror type, ProcessingEnvironment processingEnv) {
    String trimmedVal = rawVal.trim();
    boolean isQuoted = isQuoted(trimmedVal);
    String unquotedVal = stripQuotes(trimmedVal);
    TypeKind kind = type.getKind();
    if (kind.isPrimitive()) {
      Object literal = parsePrimitiveLiteral(trimmedVal, kind);
      if (literal != null || isQuoted) {
        return literal;
      }
      // The value may be a constant field, such as java.lang.Long.MIN_VALUE.
      Object constant = constantValue(unquotedVal, processingEnv.getElementUtils());
      return constant == null ? null : convertConstant(constant, kind);
    } else if (kind == TypeKind.DECLARED) {
      DeclaredType dt = (DeclaredType) type;
      TypeElement dtElt = (TypeElement) dt.asElement();
      if (dtElt.getQualifiedName().contentEquals("java.lang.String")) {
        if (isQuoted) {
          return unquotedVal;
        }
        // The value may be a constant field, such as java.io.File.separator.
        Object constant = constantValue(unquotedVal, processingEnv.getElementUtils());
        return constant instanceof String ? constant : null;
      } else if (dtElt.getKind() == ElementKind.ENUM) {
        return enumConstant(unquotedVal, dtElt);
      } else if (dtElt.getQualifiedName().contentEquals("java.lang.Class")) {
        String className = unquotedVal.replaceAll("\\.class$", "");
        TypeMirror literalType = classLiteralType(className, processingEnv);
        if (literalType == null || !isClassLiteralAssignable(literalType, dt, processingEnv)) {
          return null;
        }
        return literalType;
      }
    }
    return null;
  }

  /**
   * Returns the constant of {@code enumType} that {@code name} names. {@code name} is a constant's
   * simple name, such as {@code CONST}, or a constant's name qualified by its enum type, such as
   * {@code p.Outer.Mode.CONST}, {@code p.Outer$Mode.CONST}, or {@code p.Outer$Mode$CONST}.
   *
   * @param name an enum constant name, possibly qualified
   * @param enumType an enum type
   * @return the constant of {@code enumType} that {@code name} names, or null if there is none
   */
  private static @Nullable VariableElement enumConstant(String name, TypeElement enumType) {
    // A '$' either separates names in the qualifier or is part of the constant's simple name, as
    // in CASH$VALUE.  So, try every '.' or '$' as the end of the qualifier, and also try no
    // qualifier.
    for (int separator = name.length() - 1; separator >= -1; separator--) {
      if (separator != -1) {
        char c = name.charAt(separator);
        if (c != '.' && c != '$') {
          continue;
        }
        // The constant is qualified by its enum type, which must be the expected enum type.
        if (!namesType(name.substring(0, separator), enumType)) {
          continue;
        }
      }
      String constName = name.substring(separator + 1);
      for (VariableElement enumField : ElementFilter.fieldsIn(enumType.getEnclosedElements())) {
        if (enumField.getKind() == ElementKind.ENUM_CONSTANT
            && enumField.getSimpleName().contentEquals(constName)) {
          return enumField;
        }
      }
    }
    return null;
  }

  /**
   * Returns true if {@code owner} names {@code type}. {@code owner} is the type's simple name, or
   * is qualified by some or all of its enclosing types and package. A nested type's name is
   * separated from its enclosing type's name by '.', as in a canonical name, or by '$', as in a
   * binary name. A '$' that is part of a type's simple name is not a separator: {@code p.Mode$Kind}
   * names the top-level type {@code Mode$Kind} in package {@code p}, or the type {@code Kind}
   * nested in {@code p.Mode}, but not a top-level type {@code Kind}.
   *
   * @param owner a possibly-qualified type name
   * @param type a type
   * @return true if {@code owner} names {@code type}
   */
  private static boolean namesType(String owner, TypeElement type) {
    String simpleName = type.getSimpleName().toString();
    if (!owner.endsWith(simpleName)) {
      return false;
    }
    String rest = owner.substring(0, owner.length() - simpleName.length());
    if (rest.isEmpty()) {
      return true;
    }
    char separator = rest.charAt(rest.length() - 1);
    rest = rest.substring(0, rest.length() - 1);
    Element enclosing = type.getEnclosingElement();
    if (enclosing instanceof TypeElement enclosingType) {
      return (separator == '.' || separator == '$') && namesType(rest, enclosingType);
    } else if (enclosing instanceof PackageElement pkg) {
      String pkgName = pkg.getQualifiedName().toString();
      return separator == '.' && (pkgName.equals(rest) || pkgName.endsWith("." + rest));
    } else {
      return false;
    }
  }

  /** A regular expression for a sequence of decimal digits, possibly with underscores. */
  private static final String DECIMAL_DIGITS = "[0-9](?:[0-9_]*[0-9])?";

  /** A regular expression for a sequence of hexadecimal digits, possibly with underscores. */
  private static final String HEX_DIGITS = "[0-9a-fA-F](?:[0-9a-fA-F_]*[0-9a-fA-F])?";

  /** A regular expression for the exponent of a decimal floating-point literal. */
  private static final String DECIMAL_EXPONENT = "[eE][+-]?" + DECIMAL_DIGITS;

  /**
   * Matches a Java floating-point literal (JLS 3.10.2), possibly preceded by a sign. It does not
   * match an integral literal, such as {@code 1} or {@code 0x1f}.
   */
  private static final Pattern FLOATING_LITERAL =
      Pattern.compile(
          "[+-]?\\s*(?:"
              // A decimal floating-point literal.
              + "(?:"
              + DECIMAL_DIGITS
              + "\\.(?:"
              + DECIMAL_DIGITS
              + ")?(?:"
              + DECIMAL_EXPONENT
              + ")?"
              + "|\\."
              + DECIMAL_DIGITS
              + "(?:"
              + DECIMAL_EXPONENT
              + ")?"
              + "|"
              + DECIMAL_DIGITS
              + DECIMAL_EXPONENT
              + ")[fFdD]?"
              // A decimal floating-point literal that has a suffix but no point and no exponent.
              + "|"
              + DECIMAL_DIGITS
              + "[fFdD]"
              // A hexadecimal floating-point literal, whose binary exponent is mandatory.
              + "|0[xX](?:"
              + HEX_DIGITS
              + "\\.?|(?:"
              + HEX_DIGITS
              + ")?\\."
              + HEX_DIGITS
              + ")[pP][+-]?"
              + DECIMAL_DIGITS
              + "[fFdD]?"
              + ")");

  /**
   * Parses a literal that is assignable to a primitive type. A character literal, such as {@code
   * 'A'}, is converted to {@code kind} as Java's assignment conversion would, so {@code 'A'} is 65
   * when {@code kind} is int.
   *
   * @param rawVal the value string, which may be enclosed in quotation marks
   * @param kind a primitive type kind
   * @return the value that {@code rawVal} represents, or null if {@code rawVal} is not a literal
   *     that is assignable to type {@code kind}
   */
  /*package-private*/ static @Nullable Object parsePrimitiveLiteral(String rawVal, TypeKind kind) {
    String trimmedVal = rawVal.trim();
    if (trimmedVal.startsWith("'") && isQuoted(trimmedVal)) {
      Character c = parseChar(stripQuotes(trimmedVal));
      return c == null ? null : convertConstant(c, kind);
    }
    String s = stripQuotes(trimmedVal);
    // An integral literal has type long if it has an "L" or "l" suffix, and type int otherwise.
    // Java widens it to the type of the element.
    boolean hasLongSuffix = s.endsWith("l") || s.endsWith("L");
    switch (kind) {
      case BOOLEAN -> {
        return parseBoolean(s);
      }
      case CHAR -> {
        if (!isQuoted(trimmedVal)) {
          // An int literal is converted to char by value, as Java's assignment conversion of a
          // constant would, so 65 is 'A' and 7 is (char) 7, not '7'.
          Long value = parseIntegralLiteral(s, false);
          if (value != null) {
            return convertConstant((int) (long) value, kind);
          }
        }
        return parseChar(s);
      }
      case LONG -> {
        return parseIntegralLiteral(s, hasLongSuffix);
      }
      case INT, SHORT, BYTE -> {
        Long value = parseIntegralLiteral(s, false);
        if (value == null) {
          return null;
        }
        long v = value;
        if (kind == TypeKind.INT) {
          return (int) v;
        } else if (kind == TypeKind.SHORT) {
          return (v >= Short.MIN_VALUE && v <= Short.MAX_VALUE) ? (Short) (short) v : null;
        } else {
          return (v >= Byte.MIN_VALUE && v <= Byte.MAX_VALUE) ? (Byte) (byte) v : null;
        }
      }
      case FLOAT, DOUBLE -> {
        // An integral literal, such as 0x1f or 10L, is assignable to a float or double element.
        Long integralValue = parseIntegralLiteral(s, hasLongSuffix);
        if (integralValue != null) {
          long v = integralValue;
          return kind == TypeKind.FLOAT ? (Object) (float) v : (Object) (double) v;
        }
        if (!hasLongSuffix && parseIntegralLiteral(s, true) != null) {
          // An int literal that is out of range, which Java rejects.
          return null;
        }
        String trimmed = s.trim();
        if (!FLOATING_LITERAL.matcher(trimmed).matches()) {
          // Not a Java floating-point literal.  For example, 09 is neither an integral literal
          // nor a floating-point literal.
          return null;
        }
        String digits = trimmed.replace("_", "").replaceAll("^([+-])\\s*", "$1");
        boolean isFloatLiteral = digits.endsWith("f") || digits.endsWith("F");
        if (kind == TypeKind.FLOAT && !isFloatLiteral) {
          // A double literal, such as 0.1 or 0.1d, is not assignable to a float element.
          return null;
        }
        try {
          // These methods accept a trailing "f", "F", "d", or "D" and hexadecimal notation.
          // A float literal is rounded to float, then widened to double if the element is double.
          // Java rejects a literal that is too large, and a nonzero literal that rounds to zero.
          if (isFloatLiteral) {
            float f = Float.parseFloat(digits);
            if (Float.isInfinite(f) || (f == 0 && hasNonzeroSignificand(digits))) {
              return null;
            }
            return kind == TypeKind.FLOAT ? (Object) f : (Object) (double) f;
          } else {
            double d = Double.parseDouble(digits);
            if (Double.isInfinite(d) || (d == 0 && hasNonzeroSignificand(digits))) {
              return null;
            }
            return d;
          }
        } catch (NumberFormatException e) {
          return null;
        }
      }
      default -> {
        return null;
      }
    }
  }

  /**
   * Returns true if the significand of a floating-point literal is nonzero. That is, the literal
   * represents a nonzero mathematical value, though it might round to zero. For example, this
   * returns true for {@code 1e-999} and false for {@code 0e-999}.
   *
   * @param literal a floating-point literal that matches {@link #FLOATING_LITERAL}, without
   *     underscores and without whitespace
   * @return true if the significand of {@code literal} contains a nonzero digit
   */
  private static boolean hasNonzeroSignificand(String literal) {
    String s = literal.toLowerCase(Locale.ROOT);
    if (s.startsWith("+") || s.startsWith("-")) {
      s = s.substring(1);
    }
    String significand;
    if (s.startsWith("0x")) {
      // A hexadecimal floating-point literal always has a binary exponent, introduced by "p".
      int p = s.indexOf('p');
      significand = s.substring(2, p == -1 ? s.length() : p);
    } else {
      int e = s.indexOf('e');
      significand = e == -1 ? s : s.substring(0, e);
      if (significand.endsWith("f") || significand.endsWith("d")) {
        significand = significand.substring(0, significand.length() - 1);
      }
    }
    for (int i = 0; i < significand.length(); i++) {
      char c = significand.charAt(i);
      if (c != '0' && c != '.') {
        return true;
      }
    }
    return false;
  }

  /**
   * Parses an integral literal according to the rules of Java: it may be decimal, hexadecimal
   * ({@code 0x}), octal (leading {@code 0}), or binary ({@code 0b}), may contain underscores
   * between digits, and may be preceded by a sign. A hexadecimal, octal, or binary literal may
   * represent a negative number, as in {@code 0xFFFFFFFF}, which is -1 as an int.
   *
   * @param s the unquoted value string
   * @param isLong true if the literal's type is long, in which case a trailing {@code L} or {@code
   *     l} is permitted; false if its type is int
   * @return the value of the literal, or null if {@code s} is not an integral literal of the given
   *     type
   */
  /*package-private*/ static @Nullable Long parseIntegralLiteral(String s, boolean isLong) {
    String t = s.trim();
    boolean negative = false;
    if (t.startsWith("-") || t.startsWith("+")) {
      negative = t.startsWith("-");
      t = t.substring(1).trim();
    }
    if (t.endsWith("l") || t.endsWith("L")) {
      if (!isLong) {
        return null;
      }
      t = t.substring(0, t.length() - 1);
    }
    if (t.isEmpty() || t.startsWith("_") || t.endsWith("_")) {
      return null;
    }

    int radix;
    String digits;
    String lower = t.toLowerCase(Locale.ROOT);
    if (lower.startsWith("0x") || lower.startsWith("0b")) {
      radix = lower.startsWith("0x") ? 16 : 2;
      digits = t.substring(2);
      if (digits.startsWith("_")) {
        return null;
      }
    } else if (t.length() > 1 && t.charAt(0) == '0') {
      radix = 8;
      digits = t.substring(1);
    } else {
      radix = 10;
      digits = t;
    }
    digits = digits.replace("_", "");
    if (digits.isEmpty() || digits.startsWith("+") || digits.startsWith("-")) {
      return null;
    }

    BigInteger magnitude;
    try {
      magnitude = new BigInteger(digits, radix);
    } catch (NumberFormatException e) {
      return null;
    }

    int bits = isLong ? 64 : 32;
    if (radix == 10) {
      BigInteger value = negative ? magnitude.negate() : magnitude;
      BigInteger min = BigInteger.ONE.shiftLeft(bits - 1).negate();
      BigInteger max = BigInteger.ONE.shiftLeft(bits - 1).subtract(BigInteger.ONE);
      if (value.compareTo(min) < 0 || value.compareTo(max) > 0) {
        return null;
      }
      return value.longValue();
    }
    // A non-decimal literal denotes a two's-complement bit pattern of the given width.
    if (magnitude.bitLength() > bits) {
      return null;
    }
    if (isLong) {
      long value = magnitude.longValue();
      return negative ? -value : value;
    } else {
      int value = magnitude.intValue();
      return (long) (negative ? -value : value);
    }
  }

  /**
   * Returns the value of a constant field, such as {@code java.lang.Long.MIN_VALUE}.
   *
   * @param s a qualified field name
   * @param elements the element utilities
   * @return the field's constant value (a boxed primitive or a String), or null if {@code s} does
   *     not name a constant field
   */
  private static @Nullable Object constantValue(String s, Elements elements) {
    int lastDot = s.lastIndexOf('.');
    if (lastDot <= 0) {
      return null;
    }
    TypeElement owner = getTypeElement(s.substring(0, lastDot), elements);
    if (owner == null) {
      return null;
    }
    VariableElement field = findField(owner, s.substring(lastDot + 1));
    return field == null ? null : field.getConstantValue();
  }

  /**
   * Returns the field named {@code fieldName} that is a member of {@code type}, whether it is
   * declared in {@code type} or inherited. A field declared in a type hides a field of the same
   * name in its supertypes.
   *
   * @param type a type
   * @param fieldName a field name
   * @return the field of {@code type} named {@code fieldName}, or null if there is none
   */
  private static @Nullable VariableElement findField(TypeElement type, String fieldName) {
    for (VariableElement field : ElementFilter.fieldsIn(type.getEnclosedElements())) {
      if (field.getSimpleName().contentEquals(fieldName)) {
        return field;
      }
    }
    List<TypeMirror> supertypes = new ArrayList<>(type.getInterfaces());
    supertypes.add(0, type.getSuperclass());
    for (TypeMirror supertype : supertypes) {
      if (supertype.getKind() == TypeKind.DECLARED) {
        // If the supertype's member named fieldName is not inherited, then it hides every field of
        // that name in the supertype's own supertypes, so none of them is inherited either.
        VariableElement field =
            findField((TypeElement) ((DeclaredType) supertype).asElement(), fieldName);
        if (field != null && isInherited(field, type)) {
          return field;
        }
      }
    }
    return null;
  }

  /**
   * Returns true if {@code subtype} inherits {@code field}, which is a member of a direct supertype
   * of {@code subtype}. A subtype does not inherit a private field, nor a package-private field
   * that is declared in another package (JLS 8.2).
   *
   * @param field a field that is a member of a direct supertype of {@code subtype}
   * @param subtype a type
   * @return true if {@code field} is a member of {@code subtype}
   */
  private static boolean isInherited(VariableElement field, TypeElement subtype) {
    Set<Modifier> modifiers = field.getModifiers();
    if (modifiers.contains(Modifier.PRIVATE)) {
      return false;
    }
    if (modifiers.contains(Modifier.PUBLIC) || modifiers.contains(Modifier.PROTECTED)) {
      return true;
    }
    return ElementUtils.enclosingPackage(field).equals(ElementUtils.enclosingPackage(subtype));
  }

  /**
   * Converts a constant value to the given primitive type, as Java's assignment conversion of a
   * constant expression would.
   *
   * @param c a constant value: a boxed primitive or a String
   * @param kind a primitive type kind
   * @return {@code c} converted to type {@code kind}, or null if it is not assignable to that type
   */
  private static @Nullable Object convertConstant(Object c, TypeKind kind) {
    if (kind == TypeKind.BOOLEAN) {
      return c instanceof Boolean ? c : null;
    }
    // True if the constant's type is int or narrower, so that it can be narrowed to byte, short,
    // or char if its value is in range.
    boolean isIntOrNarrower =
        c instanceof Integer || c instanceof Short || c instanceof Byte || c instanceof Character;
    boolean isIntegral = isIntOrNarrower || c instanceof Long;
    // The constant's value, if its type is integral; otherwise 0.
    long integral;
    if (c instanceof Character ch) {
      integral = ch.charValue();
    } else if (isIntegral) {
      integral = ((Number) c).longValue();
    } else {
      integral = 0;
    }
    return switch (kind) {
      case CHAR ->
          isIntOrNarrower && integral >= Character.MIN_VALUE && integral <= Character.MAX_VALUE
              ? (Character) (char) integral
              : null;
      case BYTE ->
          isIntOrNarrower && integral >= Byte.MIN_VALUE && integral <= Byte.MAX_VALUE
              ? (Byte) (byte) integral
              : null;
      case SHORT ->
          isIntOrNarrower && integral >= Short.MIN_VALUE && integral <= Short.MAX_VALUE
              ? (Short) (short) integral
              : null;
      case INT -> isIntOrNarrower ? (Integer) (int) integral : null;
      case LONG -> isIntegral ? (Long) integral : null;
      case FLOAT -> isIntegral ? (Float) (float) integral : (c instanceof Float ? c : null);
      case DOUBLE ->
          isIntegral
              ? (Double) (double) integral
              : ((c instanceof Float || c instanceof Double)
                  ? (Double) ((Number) c).doubleValue()
                  : null);
      default -> null;
    };
  }

  /**
   * Returns the type represented by a class literal name.
   *
   * @param className a class literal name without the {@code .class} suffix
   * @param processingEnv the processing environment
   * @return the class literal's type, or null if {@code className} does not name a type
   */
  private static @Nullable TypeMirror classLiteralType(
      String className, ProcessingEnvironment processingEnv) {
    int dimensions = 0;
    while (className.endsWith("[]")) {
      dimensions++;
      className = className.substring(0, className.length() - 2);
    }

    Types types = processingEnv.getTypeUtils();
    TypeMirror result =
        switch (className) {
          case "boolean" -> types.getPrimitiveType(TypeKind.BOOLEAN);
          case "byte" -> types.getPrimitiveType(TypeKind.BYTE);
          case "short" -> types.getPrimitiveType(TypeKind.SHORT);
          case "int" -> types.getPrimitiveType(TypeKind.INT);
          case "long" -> types.getPrimitiveType(TypeKind.LONG);
          case "char" -> types.getPrimitiveType(TypeKind.CHAR);
          case "float" -> types.getPrimitiveType(TypeKind.FLOAT);
          case "double" -> types.getPrimitiveType(TypeKind.DOUBLE);
          case "void" -> types.getNoType(TypeKind.VOID);
          default -> {
            TypeElement classTypeElt = getTypeElement(className, processingEnv.getElementUtils());
            // Erase, because that is what javac stores for a class literal and what
            // AnnotationBuilder.setValue(CharSequence, TypeMirror) does.
            yield classTypeElt == null ? null : types.erasure(classTypeElt.asType());
          }
        };
    if (result == null || (dimensions > 0 && result.getKind() == TypeKind.VOID)) {
      return null;
    }
    if (dimensions == 0 && result.getKind().isPrimitive()) {
      // Box, because that is what AnnotationBuilder.setValue(CharSequence, TypeMirror) does, and
      // an annotation read from an annotations.xml file should be indistinguishable from one that
      // the Checker Framework builds itself.  Only a scalar is boxed:  `int[]` is a reference
      // type, which AnnotationBuilder leaves alone.
      result = types.boxedClass((PrimitiveType) result).asType();
    }
    for (int i = 0; i < dimensions; i++) {
      result = types.getArrayType(result);
    }
    return result;
  }

  /**
   * Returns true if a class literal is assignable to an annotation element of type {@code
   * classType}, which is {@code Class} or an instantiation of it, such as {@code Class<? extends
   * Number>}.
   *
   * <p>The check uses the class literal's Java expression type. For example, the type of {@code
   * int.class} is {@code Class<Integer>}, so {@code int.class} is assignable to {@code Class<?
   * extends Integer>}, and the type of {@code void.class} is {@code Class<Void>}.
   *
   * @param literalType the type that a class literal names, as returned by {@link
   *     #classLiteralType}
   * @param classType the type of the annotation element
   * @param processingEnv the processing environment
   * @return true if the class literal is assignable to {@code classType}
   */
  private static boolean isClassLiteralAssignable(
      TypeMirror literalType, DeclaredType classType, ProcessingEnvironment processingEnv) {
    List<? extends TypeMirror> typeArgs = classType.getTypeArguments();
    if (typeArgs.size() != 1) {
      // The element type is raw Class, to which every class literal is assignable.
      return true;
    }
    Types types = processingEnv.getTypeUtils();
    // The type argument of the class literal's type.
    TypeMirror literalArg;
    if (literalType.getKind() == TypeKind.VOID) {
      TypeElement voidElt = processingEnv.getElementUtils().getTypeElement("java.lang.Void");
      if (voidElt == null) {
        return false;
      }
      literalArg = voidElt.asType();
    } else if (literalType.getKind().isPrimitive()) {
      literalArg = types.boxedClass((PrimitiveType) literalType).asType();
    } else {
      literalArg = literalType;
    }
    // A class literal's type argument is raw, as in Class<ArrayList> for ArrayList.class.  Compare
    // it to the unerased bound or type argument, as javac does:  IntegerList.class is not
    // assignable to Class<? extends List<String>> if IntegerList implements List<Integer>, and
    // List.class is not assignable to Class<List<String>>.
    TypeMirror typeArg = typeArgs.get(0);
    if (typeArg.getKind() == TypeKind.WILDCARD) {
      WildcardType wildcard = (WildcardType) typeArg;
      TypeMirror extendsBound = wildcard.getExtendsBound();
      TypeMirror superBound = wildcard.getSuperBound();
      if (extendsBound != null) {
        return types.isSubtype(literalArg, extendsBound);
      } else if (superBound != null) {
        // The literal's type argument is raw, so erasing the bound is exact.
        return types.isSubtype(types.erasure(superBound), literalArg);
      } else {
        return true;
      }
    }
    return types.isSameType(literalArg, typeArg);
  }

  /**
   * Returns the {@link TypeElement} for the given class name, which may use either '.' or '$' to
   * separate the name of a nested class from the name of its enclosing class. This method first
   * looks up {@code className} unchanged, so that it finds a class whose name contains a literal
   * '$', such as {@code p.My$Class}. If that lookup fails, this method looks up {@code className}
   * with each '$' replaced by '.', and it returns the result only if the result's binary name is
   * {@code className}. Thus, a request for a top-level class {@code p.A$B} that does not exist does
   * not yield a different class {@code p.A.B} whose binary name is {@code p.A.B}.
   *
   * @param className a class name read from an {@code annotations.xml} file
   * @param elements the element utilities
   * @return the {@link TypeElement} for {@code className}, or null if there is none
   */
  @SuppressWarnings("signature:argument") // an annotations.xml file contains canonical names
  private static @Nullable TypeElement getTypeElement(String className, Elements elements) {
    TypeElement result = elements.getTypeElement(className);
    if (result == null && className.indexOf('$') != -1) {
      result = elements.getTypeElement(className.replace('$', '.'));
      if (result != null && !ElementUtils.getBinaryName(result).equals(className)) {
        result = null;
      }
    }
    return result;
  }

  /**
   * Parses a boolean literal. Unlike {@link Boolean#parseBoolean}, which treats every string other
   * than "true" as false, this returns null for a string that is not a boolean literal.
   *
   * @param s a string
   * @return the boolean that {@code s} represents, or null if {@code s} is not a boolean literal
   */
  static @Nullable Boolean parseBoolean(String s) {
    if (s.equalsIgnoreCase("true")) {
      return true;
    } else if (s.equalsIgnoreCase("false")) {
      return false;
    } else {
      return null;
    }
  }

  /**
   * Parses a char literal value string, interpreting escape sequences. The argument has already had
   * its enclosing quotation marks, if any, stripped by {@link #stripQuotes}, which also interprets
   * escape sequences; this method interprets escape sequences in an unquoted value.
   *
   * @param s the unquoted string
   * @return the char that {@code s} represents, or null if {@code s} is not a char literal
   */
  /*package*/ static @Nullable Character parseChar(String s) {
    if (s.length() == 1) {
      return s.charAt(0);
    }
    if (s.length() < 2 || s.charAt(0) != '\\') {
      // The empty string, or more than one character with no escape sequence.
      return null;
    }
    String escape = s.substring(1);
    if (escape.length() == 1) {
      Character simpleEscape =
          switch (escape.charAt(0)) {
            case 'n' -> '\n';
            case 'r' -> '\r';
            case 't' -> '\t';
            case 'b' -> '\b';
            case 'f' -> '\f';
            case 's' -> ' ';
            case '\'' -> '\'';
            case '"' -> '"';
            case '\\' -> '\\';
            default -> null;
          };
      if (simpleEscape != null) {
        return simpleEscape;
      }
    }
    if (escape.charAt(0) == 'u') {
      // A unicode escape may contain more than one 'u', as in a backslash followed by
      // "uuu0041".
      int hexStart = 1;
      while (hexStart < escape.length() && escape.charAt(hexStart) == 'u') {
        hexStart++;
      }
      String hex = escape.substring(hexStart);
      if (hex.length() != 4 || !isHexDigits(hex)) {
        return null;
      }
      return (char) Integer.parseInt(hex, 16);
    }
    // An octal escape is 1 to 3 octal digits, with value at most 0377.
    if (escape.length() <= 3 && isOctalDigits(escape)) {
      int value = Integer.parseInt(escape, 8);
      if (value <= 0377) {
        return (char) value;
      }
    }
    return null;
  }

  /**
   * Returns true if every character of {@code s} is a hexadecimal digit.
   *
   * @param s a non-empty string
   * @return true if every character of {@code s} is a hexadecimal digit
   */
  private static boolean isHexDigits(String s) {
    for (int i = 0; i < s.length(); i++) {
      if (Character.digit(s.charAt(i), 16) == -1) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if every character of {@code s} is an octal digit.
   *
   * @param s a non-empty string
   * @return true if every character of {@code s} is an octal digit
   */
  private static boolean isOctalDigits(String s) {
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c < '0' || c > '7') {
        return false;
      }
    }
    return true;
  }

  /**
   * Strips surrounding single or double quotation marks from a string literal value, and interprets
   * the Java escape sequences within it.
   *
   * @param s the string to strip quotes from
   * @return the string without surrounding quotes and with escape sequences interpreted
   */
  /*package*/ static String stripQuotes(String s) {
    s = s.trim();
    if (isQuoted(s)) {
      // StringsP.unescapeJava does not interpret the escape sequence for a space, so replace it by
      // the equivalent octal escape sequence first.
      String body = SPACE_ESCAPE.matcher(s.substring(1, s.length() - 1)).replaceAll("$1\\\\040");
      return StringsP.unescapeJava(body);
    }
    return s;
  }

  /**
   * Translates the Unicode escapes in {@code s}, as Java does before tokenizing source code (JLS
   * 3.3). A backslash begins a Unicode escape only if it is preceded by an even number of
   * contiguous backslashes in {@code s}. A backslash that results from translating a Unicode escape
   * does not begin another escape. Other escape sequences, such as a backslash followed by "n", are
   * left alone. For example, a backslash followed by "u005cn" is translated to a backslash followed
   * by "n", which denotes a newline in a string literal.
   *
   * @param s a string
   * @return {@code s} with its Unicode escapes translated, or null if {@code s} contains a
   *     malformed Unicode escape
   */
  /*package-private*/ static @Nullable String translateUnicodeEscapes(String s) {
    if (s.indexOf('\\') == -1) {
      return s;
    }
    StringBuilder sb = new StringBuilder(s.length());
    // The number of contiguous backslashes in s that immediately precede index i.
    int precedingBackslashes = 0;
    int i = 0;
    while (i < s.length()) {
      char c = s.charAt(i);
      if (c == '\\'
          && precedingBackslashes % 2 == 0
          && i + 1 < s.length()
          && s.charAt(i + 1) == 'u') {
        int hexStart = i + 1;
        while (hexStart < s.length() && s.charAt(hexStart) == 'u') {
          hexStart++;
        }
        if (hexStart + 4 > s.length() || !isHexDigits(s.substring(hexStart, hexStart + 4))) {
          return null;
        }
        sb.append((char) Integer.parseInt(s.substring(hexStart, hexStart + 4), 16));
        i = hexStart + 4;
        precedingBackslashes = 0;
      } else {
        sb.append(c);
        precedingBackslashes = (c == '\\') ? precedingBackslashes + 1 : 0;
        i++;
      }
    }
    return sb.toString();
  }

  /**
   * Matches the escape sequence for a space: a backslash followed by "s", where the backslash is
   * not itself escaped (that is, it is preceded by an even number of backslashes). Group 1 is the
   * preceding backslashes.
   */
  private static final Pattern SPACE_ESCAPE = Pattern.compile("(?<!\\\\)((?:\\\\\\\\)*)\\\\s");

  /**
   * Returns true if {@code s} is enclosed in single or double quotation marks.
   *
   * @param s a trimmed string
   * @return true if {@code s} is enclosed in single or double quotation marks
   */
  private static boolean isQuoted(String s) {
    return s.length() >= 2
        && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))
        && !lastCharIsEscaped(s);
  }

  /**
   * Returns true if the last character of {@code s} is escaped by a preceding backslash; that is,
   * the last character is preceded by an odd number of backslashes.
   *
   * @param s a string of length at least 2
   * @return true if the last character of {@code s} is escaped
   */
  private static boolean lastCharIsEscaped(String s) {
    int backslashes = 0;
    for (int i = s.length() - 2; i >= 0 && s.charAt(i) == '\\'; i--) {
      backslashes++;
    }
    return backslashes % 2 == 1;
  }

  /**
   * Parses an array literal in IntelliJ IDEA external annotations file format (e.g., {@code {val1,
   * val2}}).
   *
   * @param s the array literal string
   * @return a list of parsed item strings
   */
  /*package*/ static List<String> parseArrayLiteral(String s) {
    s = s.trim();
    if (s.startsWith("{") && s.endsWith("}")) {
      s = s.substring(1, s.length() - 1).trim();
    }
    if (s.isEmpty()) {
      return Collections.emptyList();
    }
    List<String> items = new ArrayList<>();
    char quoteChar = '\0';
    boolean escaped = false;
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (escaped) {
        sb.append(c);
        escaped = false;
      } else if (c == '\\') {
        escaped = true;
        sb.append(c);
      } else if (quoteChar == '\0' && (c == '"' || c == '\'')) {
        quoteChar = c;
        sb.append(c);
      } else if (quoteChar != '\0' && c == quoteChar) {
        quoteChar = '\0';
        sb.append(c);
      } else if (c == ',' && quoteChar == '\0') {
        items.add(sb.toString().trim());
        sb.setLength(0);
      } else {
        sb.append(c);
      }
    }
    if (sb.length() > 0) {
      items.add(sb.toString().trim());
    }
    return items;
  }

  /** Represents a parsed IntelliJ item signature. */
  /* package-private */ static final class ParsedItemSignature {
    /** Fully qualified class name. */
    final String className;

    /** Simple member name (method name, constructor name, or field name), or null for class. */
    final @Nullable String memberName;

    /** List of parameter type names for executable members. */
    final List<String> paramTypes;

    /** Zero-based parameter index, or -1 if the target is not a parameter. */
    final int paramIndex;

    /** True if the target is a method or constructor. */
    final boolean isMethodOrConstructor;

    /** True if the target is a constructor. */
    final boolean isConstructor;

    /** True if the target is a field. */
    final boolean isField;

    /** True if the target is a class. */
    final boolean isClass;

    /**
     * Creates a new {@link ParsedItemSignature}.
     *
     * @param className fully qualified class name
     * @param memberName member name or null
     * @param paramTypes list of parameter type names
     * @param paramIndex parameter index or -1
     * @param isMethodOrConstructor true if method or constructor
     * @param isConstructor true if constructor
     * @param isField true if field
     * @param isClass true if class
     */
    ParsedItemSignature(
        String className,
        @Nullable String memberName,
        List<String> paramTypes,
        int paramIndex,
        boolean isMethodOrConstructor,
        boolean isConstructor,
        boolean isField,
        boolean isClass) {
      this.className = className;
      this.memberName = memberName;
      this.paramTypes = paramTypes;
      this.paramIndex = paramIndex;
      this.isMethodOrConstructor = isMethodOrConstructor;
      this.isConstructor = isConstructor;
      this.isField = isField;
      this.isClass = isClass;
    }

    /**
     * Returns true if the item signature was malformed, so it names no program element.
     *
     * @return true if the item signature was malformed
     */
    boolean isMalformed() {
      return !isMethodOrConstructor && !isField && !isClass;
    }
  }

  /**
   * Parses an IntelliJ item signature string into a {@link ParsedItemSignature}.
   *
   * <p>Examples:
   *
   * <ul>
   *   <li>Class: {@code "java.lang.String"}
   *   <li>Field: {@code "java.lang.String CASE_INSENSITIVE_ORDER"}
   *   <li>Field with type: {@code "java.lang.String java.util.Comparator CASE_INSENSITIVE_ORDER"}
   *   <li>Method: {@code "java.lang.String java.lang.String substring(int, int)"}
   *   <li>Method param: {@code "java.lang.String java.lang.String concat(java.lang.String) 0"}
   *   <li>Constructor: {@code "java.lang.String java.lang.String(byte[], int)"}
   *   <li>Constructor param: {@code "java.lang.String java.lang.String(byte[], int) 1"}
   * </ul>
   *
   * <p>If {@code sig} is malformed, the result's {@link ParsedItemSignature#isMalformed} method
   * returns true.
   *
   * @param sig the raw signature string from the XML item name attribute
   * @return the parsed item signature
   */
  /* package-private */ static ParsedItemSignature parseSignature(String sig) {
    sig = sig.trim();
    int lastParen = sig.lastIndexOf(')');
    if (lastParen != -1) {
      // Method, Constructor, or Parameter
      int firstParen = sig.indexOf('(');
      if (firstParen == -1 || firstParen > lastParen) {
        return new ParsedItemSignature(
            sig, null, Collections.emptyList(), -1, false, false, false, false);
      }
      String trailing = sig.substring(lastParen + 1).trim();
      // -1 means the signature names the method or constructor itself, not one of its
      // parameters.
      int paramIndex = -1;
      if (!trailing.isEmpty()) {
        try {
          paramIndex = Integer.parseInt(trailing);
        } catch (NumberFormatException e) {
          // The signature is malformed: the only thing that may follow the parameter list is a
          // parameter index.
          return new ParsedItemSignature(
              sig, null, Collections.emptyList(), -1, false, false, false, false);
        }
        if (paramIndex < 0) {
          // The signature is malformed: a parameter index is non-negative.
          return new ParsedItemSignature(
              sig, null, Collections.emptyList(), -1, false, false, false, false);
        }
      }

      String paramListStr = sig.substring(firstParen + 1, lastParen).trim();
      List<String> paramTypes = parseParameterTypes(paramListStr);
      if (paramTypes == null) {
        // The signature is malformed: some parameter type is empty.
        return new ParsedItemSignature(
            sig, null, Collections.emptyList(), -1, false, false, false, false);
      }

      String beforeParen = sig.substring(0, firstParen).trim();
      String[] parts = beforeParen.split("\\s+");

      String className = parts[0];
      String memberName = null;
      boolean isConstructor = false;

      String simpleClassName = getSimpleName(className);

      if (parts.length == 1) {
        isConstructor = true;
        memberName = simpleClassName;
      } else if (parts.length == 2) {
        String name = parts[1];
        if (name.equals(className) || name.equals(simpleClassName) || name.equals("<init>")) {
          isConstructor = true;
          memberName = simpleClassName;
        } else {
          memberName = name;
        }
      } else {
        isConstructor = false;
        memberName = parts[parts.length - 1];
      }

      return new ParsedItemSignature(
          className, memberName, paramTypes, paramIndex, true, isConstructor, false, false);
    } else {
      // Class or Field
      String[] parts = sig.split("\\s+");
      if (parts.length == 1) {
        return new ParsedItemSignature(
            parts[0], null, Collections.emptyList(), -1, false, false, false, true);
      } else {
        return new ParsedItemSignature(
            parts[0],
            parts[parts.length - 1],
            Collections.emptyList(),
            -1,
            false,
            false,
            true,
            false);
      }
    }
  }

  /**
   * Parses the comma-separated parameter type list from inside parentheses.
   *
   * @param paramContent the raw string of parameter types
   * @return a list of trimmed parameter type strings, or null if some parameter type is empty, as
   *     in {@code "java.lang.String,"}
   */
  private static @Nullable List<String> parseParameterTypes(String paramContent) {
    if (paramContent.isEmpty()) {
      return Collections.emptyList();
    }
    List<String> paramTypes = new ArrayList<>();
    int depth = 0;
    StringBuilder current = new StringBuilder();
    for (int i = 0; i < paramContent.length(); i++) {
      char c = paramContent.charAt(i);
      if (c == '<') {
        depth++;
        current.append(c);
      } else if (c == '>') {
        depth--;
        current.append(c);
      } else if (c == ',' && depth == 0) {
        paramTypes.add(current.toString().trim());
        current.setLength(0);
      } else {
        current.append(c);
      }
    }
    paramTypes.add(current.toString().trim());
    for (String paramType : paramTypes) {
      if (paramType.isEmpty()) {
        return null;
      }
    }
    return paramTypes;
  }

  /**
   * Returns the simple class name from a binary or qualified class name.
   *
   * @param className the fully qualified or binary class name
   * @return the simple class name
   */
  private static String getSimpleName(String className) {
    int lastDot = Math.max(className.lastIndexOf('.'), className.lastIndexOf('$'));
    return lastDot != -1 ? className.substring(lastDot + 1) : className;
  }

  /**
   * Applies parsed annotations to the target element in {@code AnnotationFileAnnotations}.
   *
   * @param itemSignature the raw signature string from the XML item
   * @param annotations the list of parsed AnnotationMirrors to apply
   * @param atypeFactory the type factory
   * @param processingEnv the processing environment
   * @param annos the annotation container to populate
   * @param parseJdkClass a procedure that parses the annotated JDK's file for the outermost class
   *     that encloses its argument into {@code annos}, if that file exists and has not been parsed
   * @param filename the name or path of the file (for diagnostic reporting)
   */
  private static void applyAnnotationsToElement(
      String itemSignature,
      List<AnnotationMirror> annotations,
      AnnotatedTypeFactory atypeFactory,
      ProcessingEnvironment processingEnv,
      AnnotationFileAnnotations annos,
      Consumer<TypeElement> parseJdkClass,
      String filename) {
    ParsedItemSignature parsed = parseSignature(itemSignature);
    Elements elements = processingEnv.getElementUtils();
    SourceChecker checker = atypeFactory.getChecker();

    if (parsed.isMalformed()) {
      checker.messageOnce(
          Diagnostic.Kind.WARNING,
          String.format("Cannot parse item name '%s' in %s", itemSignature, filename));
      return;
    }

    TypeElement classElem = getTypeElement(parsed.className, elements);
    if (classElem == null) {
      if (parsed.isClass) {
        // IntelliJ IDEA writes an annotation on a package using the package name as the item
        // name, as in <item name="java.lang">.  A package name is not syntactically
        // distinguishable from a class name, so resolution determines which it is.
        PackageElement packageElem = elements.getPackageElement(parsed.className);
        if (packageElem != null) {
          for (AnnotationMirror am : annotations) {
            recordDeclAnnotationIfApplicable(packageElem, am, annos);
          }
          return;
        }
      }
      warnClassNotFound(checker, "Class not found: " + parsed.className);
      return;
    }

    // If the annotated JDK has a file for the class, then parse it now, so that an item modifies
    // the annotated JDK's type for an element rather than replacing it with the type derived from
    // bytecode.  Otherwise, an item that annotates a method's return type would discard the
    // annotated JDK's annotations on the method's parameters.
    parseJdkClass.accept(classElem);

    // A type annotation that this checker does not support, or a declaration annotation, does not
    // change the element's type.  If the item has no supported type qualifier, then do not install
    // an annotated type for the element.
    //
    // This parser does not mark an element that an item annotates as being from a stub file (that
    // is, with @FromStubFile).  An item annotates only part of the element's type, such as one
    // parameter of a method, so the defaults for unchecked bytecode still apply to every other
    // part, such as the method's return type.  (The annotated JDK marks each element that its
    // files declare.)
    List<AnnotationMirror> qualifiers = new ArrayList<>(annotations.size());
    for (AnnotationMirror am : annotations) {
      if (atypeFactory.isSupportedQualifier(am)) {
        qualifiers.add(am);
      }
    }

    if (parsed.isMethodOrConstructor) {
      ExecutableElement execElem =
          findMatchingExecutable(
              classElem,
              parsed.memberName,
              parsed.paramTypes,
              parsed.isConstructor,
              processingEnv.getTypeUtils());
      if (execElem == null) {
        warnNotFound(
            checker,
            (parsed.isConstructor ? "Constructor" : "Method")
                + " not found: "
                + parsed.memberName
                + " in "
                + parsed.className);
        return;
      }

      if (parsed.paramIndex >= execElem.getParameters().size()) {
        warnNotFound(
            checker,
            "Parameter index "
                + parsed.paramIndex
                + " out of bounds for "
                + parsed.memberName
                + " in "
                + parsed.className);
        return;
      }

      VariableElement paramElem =
          parsed.paramIndex >= 0 ? execElem.getParameters().get(parsed.paramIndex) : null;
      Element target = paramElem != null ? paramElem : execElem;
      for (AnnotationMirror am : annotations) {
        recordDeclAnnotationIfApplicable(target, am, annos);
      }
      if (qualifiers.isEmpty()) {
        return;
      }

      AnnotatedExecutableType methodType =
          (AnnotatedExecutableType)
              annos.atypes.computeIfAbsent(execElem, e -> atypeFactory.fromElement(execElem));
      AnnotatedTypeMirror targetType;
      if (paramElem != null) {
        targetType = methodType.getParameterTypes().get(parsed.paramIndex);
        annos.atypes.put(paramElem, targetType);
      } else {
        targetType = methodType.getReturnType();
      }
      for (AnnotationMirror am : qualifiers) {
        targetType.replaceAnnotation(am);
      }
    } else if (parsed.isField && parsed.memberName != null) {
      VariableElement fieldElem = null;
      for (VariableElement f : ElementFilter.fieldsIn(classElem.getEnclosedElements())) {
        if (f.getSimpleName().contentEquals(parsed.memberName)) {
          fieldElem = f;
          break;
        }
      }
      if (fieldElem == null) {
        warnNotFound(checker, "Field not found: " + parsed.memberName + " in " + parsed.className);
        return;
      }
      applyAnnotationsToDeclaration(fieldElem, annotations, qualifiers, atypeFactory, annos);
    } else if (parsed.isClass) {
      applyAnnotationsToDeclaration(classElem, annotations, qualifiers, atypeFactory, annos);
    }
  }

  /**
   * Applies parsed annotations to a field or class.
   *
   * @param elt the field or class
   * @param annotations the parsed annotations
   * @param qualifiers the elements of {@code annotations} that are supported type qualifiers
   * @param atypeFactory the type factory
   * @param annos the annotation container to populate
   */
  private static void applyAnnotationsToDeclaration(
      Element elt,
      List<AnnotationMirror> annotations,
      List<AnnotationMirror> qualifiers,
      AnnotatedTypeFactory atypeFactory,
      AnnotationFileAnnotations annos) {
    for (AnnotationMirror am : annotations) {
      recordDeclAnnotationIfApplicable(elt, am, annos);
    }
    if (qualifiers.isEmpty()) {
      return;
    }
    AnnotatedTypeMirror type =
        annos.atypes.computeIfAbsent(elt, e -> atypeFactory.fromElement(elt));
    for (AnnotationMirror am : qualifiers) {
      type.replaceAnnotation(am);
    }
  }

  /**
   * Records a declaration annotation on the given element if applicable.
   *
   * @param elt the element to annotate
   * @param am the annotation mirror to record
   * @param annos the annotation storage
   */
  private static void recordDeclAnnotationIfApplicable(
      Element elt, AnnotationMirror am, AnnotationFileAnnotations annos) {
    Target target = am.getAnnotationType().asElement().getAnnotation(Target.class);
    if (AnnotationUtils.getElementKindsForTarget(target).contains(elt.getKind())) {
      String eltName = ElementUtils.getQualifiedName(elt);
      annos.declAnnos.computeIfAbsent(eltName, k -> new AnnotationMirrorSet()).add(am);
    }
  }

  /**
   * Finds the matching constructor or method in a given class.
   *
   * @param classElem the enclosing TypeElement
   * @param methodName the method name, or null for constructors
   * @param expectedParamTypes the list of expected parameter type strings
   * @param isConstructor true if searching for a constructor
   * @param types the type utilities
   * @return the matching {@link ExecutableElement}, or null if not found
   */
  private static @Nullable ExecutableElement findMatchingExecutable(
      TypeElement classElem,
      @Nullable String methodName,
      List<String> expectedParamTypes,
      boolean isConstructor,
      Types types) {
    List<ExecutableElement> candidates =
        isConstructor
            ? ElementFilter.constructorsIn(classElem.getEnclosedElements())
            : ElementFilter.methodsIn(classElem.getEnclosedElements());

    // Pass 1: exact match
    for (ExecutableElement candidate : candidates) {
      if (matchesExecutable(
          candidate, methodName, expectedParamTypes, isConstructor, false, types)) {
        return candidate;
      }
    }
    // Pass 2: fallback match allowing the erasure of type variables
    for (ExecutableElement candidate : candidates) {
      if (matchesExecutable(
          candidate, methodName, expectedParamTypes, isConstructor, true, types)) {
        return candidate;
      }
    }
    return null;
  }

  /**
   * Tests whether an executable candidate matches the given method name and expected parameter
   * types.
   *
   * @param candidate the executable element candidate
   * @param methodName the expected method name, or null for constructors
   * @param expectedParamTypes the expected parameter type names
   * @param isConstructor true if searching for a constructor
   * @param allowTypeVarErasure true if type variables are allowed to match their erasure
   * @param types the type utilities
   * @return true if candidate matches
   */
  private static boolean matchesExecutable(
      ExecutableElement candidate,
      @Nullable String methodName,
      List<String> expectedParamTypes,
      boolean isConstructor,
      boolean allowTypeVarErasure,
      Types types) {
    if (!isConstructor
        && methodName != null
        && !candidate.getSimpleName().contentEquals(methodName)) {
      return false;
    }
    List<? extends VariableElement> params = candidate.getParameters();
    if (params.size() != expectedParamTypes.size()) {
      return false;
    }
    for (int i = 0; i < params.size(); i++) {
      if (!typeMatches(
          params.get(i).asType(), expectedParamTypes.get(i), allowTypeVarErasure, types)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Compares a {@link TypeMirror} with an expected type signature string from IntelliJ.
   *
   * @param typeMirror the type mirror of the element parameter
   * @param expectedTypeStr the expected type name string
   * @param allowTypeVarErasure true if type variables should match their erasure as fallback
   * @param types the type utilities
   * @return true if the type matches
   */
  private static boolean typeMatches(
      TypeMirror typeMirror, String expectedTypeStr, boolean allowTypeVarErasure, Types types) {
    expectedTypeStr = expectedTypeStr.trim();
    if (expectedTypeStr.endsWith("...")) {
      expectedTypeStr = expectedTypeStr.substring(0, expectedTypeStr.length() - 3) + "[]";
    }

    if (typeMirror.getKind() == TypeKind.ARRAY) {
      if (!expectedTypeStr.endsWith("[]")) {
        return false;
      }
      return typeMatches(
          ((ArrayType) typeMirror).getComponentType(),
          expectedTypeStr.substring(0, expectedTypeStr.length() - 2),
          allowTypeVarErasure,
          types);
    }

    if (expectedTypeStr.endsWith("[]")) {
      return false;
    }

    // Strip generics from expectedTypeStr for comparison (e.g. List<String> -> List)
    String rawExpected = removeTypeArguments(expectedTypeStr).trim();

    if (typeMirror.getKind().isPrimitive()) {
      return typeMirror.getKind().name().toLowerCase(Locale.ROOT).equals(rawExpected);
    }

    if (typeMirror.getKind() == TypeKind.DECLARED) {
      DeclaredType dt = (DeclaredType) typeMirror;
      TypeElement te = (TypeElement) dt.asElement();
      // An item name can give a nested class by its canonical name, as in p.Outer.Inner, or by
      // its binary name, as in p.Outer$Inner.  Compare to the actual names rather than replacing
      // each '$' by '.', because a '$' can also be a literal part of a class's simple name.
      return te.getQualifiedName().contentEquals(rawExpected)
          || ElementUtils.getBinaryName(te).equals(rawExpected);
    }

    if (typeMirror.getKind() == TypeKind.TYPEVAR) {
      TypeVariable tv = (TypeVariable) typeMirror;
      String tvName = tv.asElement().getSimpleName().toString();
      return tvName.equals(rawExpected)
          || (allowTypeVarErasure && typeMatches(types.erasure(tv), rawExpected, false, types));
    }

    return false;
  }

  /**
   * Returns {@code typeStr} with each type-argument list, including nested ones, removed. For
   * example, returns {@code p.Outer.Inner} for {@code p.Outer<java.lang.String>.Inner<T>}.
   *
   * @param typeStr a type, as IntelliJ IDEA writes it in an item name
   * @return {@code typeStr} without type arguments
   */
  /* package-private */ static String removeTypeArguments(String typeStr) {
    StringBuilder result = new StringBuilder(typeStr.length());
    int depth = 0;
    for (int i = 0; i < typeStr.length(); i++) {
      char c = typeStr.charAt(i);
      if (c == '<') {
        depth++;
      } else if (c == '>') {
        depth--;
      } else if (depth == 0) {
        result.append(c);
      }
    }
    return result.toString();
  }
}
