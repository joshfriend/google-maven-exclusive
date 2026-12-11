package com.fueledbycaffeine.gmavenrules

import java.io.IOException
import java.io.InputStream
import java.util.TreeSet
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.SAXException

/** Reads the group names from Google Maven's `master-index.xml`. */
internal object MasterIndexXml {
  @Throws(IOException::class)
  fun readGroups(input: InputStream): Set<String> {
    val master = parse(input)
    if (master.documentElement.tagName != "metadata") {
      throw IOException("Google Maven returned an unexpected master-index document.")
    }
    val groups = TreeSet<String>()
    val children = master.documentElement.childNodes
    for (index in 0 until children.length) {
      (children.item(index) as? Element)?.let { groups.add(it.tagName) }
    }
    if (groups.isEmpty()) {
      throw IOException("Google Maven master index contained no groups")
    }
    return groups
  }

  private fun parse(input: InputStream): Document {
    val factory = DocumentBuilderFactory.newInstance()
    val builder =
      try {
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        factory.isXIncludeAware = false
        factory.isExpandEntityReferences = false
        factory.newDocumentBuilder()
      } catch (exception: ParserConfigurationException) {
        throw IOException("Could not configure the Google Maven index parser.", exception)
      } catch (exception: IllegalArgumentException) {
        throw IOException("Could not secure the Google Maven index parser.", exception)
      }
    return try {
      builder.parse(input)
    } catch (exception: SAXException) {
      throw IOException("Google Maven returned an invalid XML index.", exception)
    }
  }
}
