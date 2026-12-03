package cn.iot.platform.carrier;

import java.io.StringReader;
import java.math.*;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;
import org.xml.sax.InputSource;

final class LegacyXml {
  static String escape(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&apos;");}
  static String jasperRequest(String key,String secret,String license,String iccid){
    return "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:j=\"http://api.jasperwireless.com/ws/schema\" xmlns:wsse=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd\"><soapenv:Header><wsse:Security><wsse:UsernameToken><wsse:Username>"+escape(key)+"</wsse:Username><wsse:Password Type=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordText\">"+escape(secret)+"</wsse:Password></wsse:UsernameToken></wsse:Security></soapenv:Header><soapenv:Body><j:GetTerminalDetailsRequest><j:licenseKey>"+escape(license)+"</j:licenseKey><j:messageId>"+UUID.randomUUID()+"</j:messageId><j:version>1.01</j:version><j:iccids><j:iccid>"+escape(iccid)+"</j:iccid></j:iccids></j:GetTerminalDetailsRequest></soapenv:Body></soapenv:Envelope>";
  }
  static Document parse(String xml){try{var f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);f.setFeature("http://xml.org/sax/features/external-general-entities",false);f.setFeature("http://xml.org/sax/features/external-parameter-entities",false);f.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD,"");f.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");var builder=f.newDocumentBuilder();builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler(){@Override public void fatalError(org.xml.sax.SAXParseException e)throws org.xml.sax.SAXException{throw e;}});return builder.parse(new InputSource(new StringReader(xml)));}catch(Exception e){throw BaseCarrierClient.failure("供应商 XML 格式异常","invalid_result");}}
  static Map<String,Object> jasperResult(String xml,String iccid){var doc=parse(xml);var terminals=doc.getElementsByTagNameNS("*","terminal");for(int i=0;i<terminals.getLength();i++){var e=(Element)terminals.item(i);if(!iccid.equals(text(e,"iccid")))continue;var m=new LinkedHashMap<String,Object>();for(String k:List.of("iccid","msisdn","imsi","imei","status","monthToDateDataUsage","ratePlan")){String v=text(e,k);if(!v.isBlank())m.put(k,v);}if(!m.containsKey("msisdn")&&!e.getAttribute("msisdn").isBlank())m.put("msisdn",e.getAttribute("msisdn"));return m;}throw BaseCarrierClient.failure("Jasper 未返回所请求卡号","identity_mismatch");}
  static BigDecimal huaweiUsage(String xml){var doc=parse(xml.replace("web:NEW_DATA_TICKET_QRsp","data").replace("web:NEW_DATA_TICKET_Qrsp","data"));String raw=text(doc.getDocumentElement(),"TOTAL_BYTES_CNT");if(raw.isBlank()||!raw.endsWith("MB"))throw BaseCarrierClient.failure("华为流量未明确返回 MB","invalid_result");return CarrierReadings.mb(raw.replace("MB","").trim(),BigDecimal.ONE);}
  private static String text(Element root,String name){var nodes=root.getElementsByTagNameNS("*",name);return nodes.getLength()==0?"":nodes.item(0).getTextContent();}
}
