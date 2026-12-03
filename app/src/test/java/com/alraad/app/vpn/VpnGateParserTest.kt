package com.alraad.app.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VpnGateParserTest {
    private val csv =
        listOf(
            "*vpn_servers",
            "#HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions," +
                "Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message," +
                "OpenVPN_ConfigData_Base64",
            "vpn1.example.com,1.2.3.4,1500,10,100000,Japan,JP,5,100,200,300,-,op1,Hello world,QUJD",
            "vpn2.example.com,5.6.7.8,2500,20,200000,Germany,DE,3,50,100,150,-,op2,Hello, with, commas,REVG",
            "short,row,only",
            "vpn4.example.com,9.9.9.9,100,5,50000,France,FR,1,10,20,30,-,op4,msg,",
            "vpn5.example.com,2.2.2.2,900,15,80000,Japan,JP,2,80,150,250,-,op5,msg,RkdI",
            "*",
        ).joinToString("\n")

    @Test
    fun parseKeepsValidRowsAndSkipsJunk() {
        val servers = VpnGateParser.parse(csv)
        assertEquals(3, servers.size)
        val first = servers[0]
        assertEquals("vpn1.example.com", first.hostName)
        assertEquals("1.2.3.4", first.ip)
        assertEquals(1500L, first.score)
        assertEquals("JP", first.countryCode)
        assertEquals("Japan", first.countryName)
        assertEquals("QUJD", first.configBase64)
    }

    @Test
    fun parseKeepsMessageCommasInsideOneColumn() {
        val servers = VpnGateParser.parse(csv)
        val germany = servers.first { it.countryCode == "DE" }
        assertEquals("REVG", germany.configBase64)
        assertEquals(2500L, germany.score)
    }

    @Test
    fun selectServerAutomaticPicksHighestScore() {
        val servers = VpnGateParser.parse(csv)
        assertEquals("vpn2.example.com", VpnGateParser.selectServer(servers, null)?.hostName)
    }

    @Test
    fun selectServerByCountryPicksHighestScoreThere() {
        val servers = VpnGateParser.parse(csv)
        assertEquals("vpn1.example.com", VpnGateParser.selectServer(servers, "JP")?.hostName)
    }

    @Test
    fun selectServerMatchesCountryCodeCaseInsensitively() {
        val servers = VpnGateParser.parse(csv)
        assertEquals("vpn1.example.com", VpnGateParser.selectServer(servers, "jp")?.hostName)
    }

    @Test
    fun selectServerUnknownCountryReturnsNull() {
        val servers = VpnGateParser.parse(csv)
        assertNull(VpnGateParser.selectServer(servers, "XX"))
    }

    @Test
    fun countryOptionsAreDistinctAndSortedByName() {
        val servers = VpnGateParser.parse(csv)
        assertEquals(
            listOf("DE" to "Germany", "JP" to "Japan"),
            VpnGateParser.countryOptions(servers),
        )
    }

    @Test
    fun parseEmptyCsvReturnsEmptyList() {
        assertEquals(emptyList<VpnServer>(), VpnGateParser.parse(""))
    }
}
