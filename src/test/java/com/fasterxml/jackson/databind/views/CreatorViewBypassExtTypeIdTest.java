package com.fasterxml.jackson.databind.views;

import com.fasterxml.jackson.annotation.*;
import com.fasterxml.jackson.databind.BaseMapTest;
import com.fasterxml.jackson.databind.ObjectMapper;

// GHSA-mhm7-754m-9p8w / [databind#5971]: `@JsonView` must be honored for plain
// (not type-id related) view-restricted creator parameters of a bean that uses
// an EXTERNAL_PROPERTY type id (the property-based-creator + external-type-id
// branch of BeanDeserializer).
public class CreatorViewBypassExtTypeIdTest extends BaseMapTest
{
    static class PublicV { }
    static class AdminV extends PublicV { }

    static abstract class Asset {
        public String name;
    }

    static class PublicAsset extends Asset { }

    // Bean with an EXTERNAL_PROPERTY type id and a plain (not type-id related)
    // view-restricted CREATOR parameter
    static class ExtTypeCreatorBean {
        final String label;
        final String password;

        @JsonTypeInfo(use = JsonTypeInfo.Id.NAME,
                include = JsonTypeInfo.As.EXTERNAL_PROPERTY,
                property = "kind")
        @JsonSubTypes({
                @JsonSubTypes.Type(value = PublicAsset.class, name = "pub")
        })
        public Asset asset;

        @JsonCreator
        public ExtTypeCreatorBean(@JsonProperty("label") String l,
                @JsonProperty("password") @JsonView(AdminV.class) String p,
                @JsonProperty("asset") Asset a) {
            label = l;
            password = p;
            asset = a;
        }
    }

    // Bean with an EXTERNAL_PROPERTY type id, property-based creator and a
    // view-restricted regular (non-creator) property, which gets buffered
    static class ExtTypeCreatorWithFieldBean {
        final String label;

        @JsonView(AdminV.class)
        public String secret;

        @JsonTypeInfo(use = JsonTypeInfo.Id.NAME,
                include = JsonTypeInfo.As.EXTERNAL_PROPERTY,
                property = "kind")
        @JsonSubTypes({
                @JsonSubTypes.Type(value = PublicAsset.class, name = "pub")
        })
        public Asset asset;

        @JsonCreator
        public ExtTypeCreatorWithFieldBean(@JsonProperty("label") String l,
                @JsonProperty("asset") Asset a) {
            label = l;
            asset = a;
        }
    }

    private final ObjectMapper MAPPER = newJsonMapper();

    /*
    /**********************************************************************
    /* Bean, external type id
    /**********************************************************************
     */

    public void testExtTypeIdBeanViewHonoredForCreatorProp() throws Exception {
        String json = aposToQuotes("{'password':'BYPASS','label':'hello','kind':'pub','asset':{'name':'foo'}}");
        ExtTypeCreatorBean b = MAPPER.readerFor(ExtTypeCreatorBean.class)
                .withView(PublicV.class).readValue(json);
        assertEquals("hello", b.label);
        assertType(b.asset, PublicAsset.class);
        assertEquals("foo", b.asset.name);
        assertNull("password should be hidden by active view", b.password);
    }

    public void testExtTypeIdBeanAdminViewStillWritesCreatorProp() throws Exception {
        String json = aposToQuotes("{'password':'OK','label':'hello','kind':'pub','asset':{'name':'foo'}}");
        ExtTypeCreatorBean b = MAPPER.readerFor(ExtTypeCreatorBean.class)
                .withView(AdminV.class).readValue(json);
        assertEquals("password should be writable under AdminV", "OK", b.password);
        assertType(b.asset, PublicAsset.class);
    }

    public void testExtTypeIdBeanViewHonoredForBufferedProp() throws Exception {
        String json = aposToQuotes("{'secret':'BYPASS','label':'hello','kind':'pub','asset':{'name':'foo'}}");
        ExtTypeCreatorWithFieldBean b = MAPPER.readerFor(ExtTypeCreatorWithFieldBean.class)
                .withView(PublicV.class).readValue(json);
        assertEquals("hello", b.label);
        assertType(b.asset, PublicAsset.class);
        assertEquals("foo", b.asset.name);
        assertNull("secret should be hidden by active view", b.secret);
    }

    public void testExtTypeIdBeanAdminViewStillWritesBufferedProp() throws Exception {
        String json = aposToQuotes("{'secret':'OK','label':'hello','kind':'pub','asset':{'name':'foo'}}");
        ExtTypeCreatorWithFieldBean b = MAPPER.readerFor(ExtTypeCreatorWithFieldBean.class)
                .withView(AdminV.class).readValue(json);
        assertEquals("secret should be writable under AdminV", "OK", b.secret);
        assertType(b.asset, PublicAsset.class);
    }
}
