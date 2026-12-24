package org.jestron.roseac.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

public class VpnTest {

    private static JsonObject json(String s) {
        return new JsonParser().parse(s.replace('\'', '"')).getAsJsonObject();
    }

    private static Vpn.Verdict check(String entry) throws IOException {
        return Vpn.proxycheck("1.2.3.4", "1.2.3.4", json("{'status':'ok','1.2.3.4':" + entry + "}"));
    }

    @Test
    public void readsProxycheck() throws IOException {
        Vpn.Verdict v = check("{'asn':'AS9009','provider':'M247','isocode':'NL','proxy':'yes','type':'VPN','risk':'66','operator':{'name':'Bir VPN'}}");
        assertEquals(Vpn.Kind.VPN, v.kind);
        assertEquals("Bir VPN AS9009", v.provider);
        assertEquals("NL", v.country);
        assertEquals(66, v.risk);
        assertEquals(Vpn.Kind.TOR, check("{'proxy':'yes','type':'TOR'}").kind);
        assertEquals(Vpn.Kind.VEKIL, check("{'proxy':'yes','type':'SOCKS5','risk':100}").kind);
        assertEquals(Vpn.Kind.VERI_MERKEZI, check("{'proxy':'no','type':'Hosting'}").kind);
        for (String t : new String[]{"Residential", "Wireless", "Business", ""}) {
            assertEquals(t, Vpn.Kind.TEMIZ, check("{'proxy':'no','type':'" + t + "','provider':'Turk Telekom','risk':0}").kind);
        }
        assertEquals("uyariyla gelen cevap da gecerli, IPv6 baska yazimla donebilir", Vpn.Kind.VPN,
                Vpn.proxycheck("2001:db8:0:0::1", "2001:db8:0:0::/64", json("{'status':'warning','message':'x','2001:db8::1':{'proxy':'yes','type':'VPN'}}")).kind);
    }

    @Test
    public void refusesToGuess() {
        for (String s : new String[]{"{'status':'denied','message':'1,000 free queries exhausted'}", "{'status':'error','message':'No valid IP'}", "{'status':'ok','1.2.3.4':{'type':'VPN'}}", "{}"}) {
            try {
                Vpn.proxycheck("1.2.3.4", "1.2.3.4", json(s));
                fail(s);
            } catch (IOException e) {
                assertFalse(e.getMessage().isEmpty());
            }
        }
    }

    @Test
    public void readsSpareServices() throws IOException {
        assertEquals(Vpn.Kind.VPN, Vpn.ipApi("a", json("{'status':'success','proxy':true,'hosting':true,'isp':'X','as':'AS1 X','countryCode':'DE'}")).kind);
        Vpn.Verdict v = Vpn.ipApi("a", json("{'status':'success','proxy':false,'hosting':true,'isp':'Hetzner','as':'AS24940 Hetzner Online','countryCode':'DE'}"));
        assertEquals(Vpn.Kind.VERI_MERKEZI, v.kind);
        assertEquals("Hetzner AS24940", v.provider);
        assertEquals(Vpn.Kind.TEMIZ, Vpn.ipApi("a", json("{'status':'success','proxy':false,'hosting':false}")).kind);
        assertEquals(Vpn.Kind.TEMIZ, Vpn.ipHub("a", json("{'block':0,'isp':'TTNET','asn':9121,'countryCode':'TR'}")).kind);
        assertEquals("TTNET AS9121", Vpn.ipHub("a", json("{'block':0,'isp':'TTNET','asn':9121,'countryCode':'TR'}")).provider);
        assertEquals(Vpn.Kind.VPN, Vpn.ipHub("a", json("{'block':1}")).kind);
        assertEquals("masum olabilir: yalniz uyari", Vpn.Kind.VERI_MERKEZI, Vpn.ipHub("a", json("{'block':2}")).kind);
    }

    @Test
    public void groupsHomeAddresses() {
        assertEquals("85.1.2.3", Vpn.address("85.1.2.3"));
        assertEquals("2a01:4f8:1:2::/64", Vpn.address("2a01:4f8:1:2:aaaa:bbbb:cccc:dddd"));
        assertEquals(Vpn.address("2a01:4f8:1:2::1"), Vpn.address("2a01:4f8:1:2:ffff::9%eth0"));
    }
}
