package com.finflow.service;

import com.finflow.dto.InvestmentDtos.Input;
import com.finflow.entity.User;
import com.finflow.enums.InvestmentType;
import com.finflow.exception.AuthException;
import com.finflow.repository.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="FINFLOW_RUN_MYSQL_TESTS",matches="true")
class InvestmentPortfolioIntegrationTest {
    @Autowired InvestmentService investments;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired JdbcTemplate database;
    private long account(){String tag=UUID.randomUUID().toString().replace("-","").substring(0,12);return users.saveAndFlush(new User("Investment portfolio test",tag,tag+"@example.invalid","+1"+String.format("%010d",Math.floorMod(UUID.randomUUID().getLeastSignificantBits(),10_000_000_000L)),passwords.encode("investment-test-password"))).getId();}
    @Test void softDeleteRestorePreservesValuationHistoryAndOwnership() {
        long owner=account(),other=account();
        try {
            var input=new Input("Test holding",InvestmentType.GOLD,new BigDecimal("100.00"),new BigDecimal("150.00"),LocalDate.now(ZoneId.of("Asia/Kolkata")),BigDecimal.TEN,"",null,"Metals","GOLD");
            var holding=investments.save(owner,null,input);long id=holding.id();
            var original=investments.portfolio(owner).totals();
            assertEquals(0,new BigDecimal("15").compareTo(holding.unitPrice()));assertEquals(0,new BigDecimal("10").compareTo(holding.averageBuyPrice()));assertEquals(0,new BigDecimal("100").compareTo(holding.portfolioShare()));
            assertNull(holding.dayChange());assertNull(holding.dayChangePercentage());
            int observations=database.queryForObject("SELECT COUNT(*) FROM investment_valuation_history WHERE investment_id=?",Integer.class,id);
            assertThrows(AuthException.class,()->investments.delete(other,id));
            investments.delete(owner,id);
            assertTrue(investments.portfolio(owner).holdings().isEmpty());assertEquals(0,BigDecimal.ZERO.compareTo(investments.portfolio(owner).totals().investedAmount()));
            assertEquals(1,investments.recentlyDeleted(owner).size());assertTrue(investments.recentlyDeleted(other).isEmpty());
            assertThrows(AuthException.class,()->investments.restore(other,id));assertThrows(AuthException.class,()->investments.get(owner,id));
            assertTrue(database.queryForObject("SELECT COUNT(*) FROM investment_valuation_history WHERE investment_id=?",Integer.class,id)>=observations);
            var restored=investments.restore(owner,id);assertEquals(id,restored.id());assertEquals("Metals",restored.sector());assertEquals("GOLD",restored.symbol());
            assertEquals(original.investedAmount(),investments.portfolio(owner).totals().investedAmount());
            assertEquals(original.profitLoss(),investments.portfolio(owner).totals().profitLoss());
            assertTrue(investments.recentlyDeleted(owner).isEmpty());
        }finally{database.update("DELETE FROM users WHERE id IN (?,?)",owner,other);}
    }
}
