package com.piggymetrics.account.service;

import com.piggymetrics.account.client.AuthServiceClient;
import com.piggymetrics.account.client.StatisticsServiceClient;
import com.piggymetrics.account.data.support.TestCaseId;
import com.piggymetrics.account.domain.Account;
import com.piggymetrics.account.domain.Currency;
import com.piggymetrics.account.domain.Item;
import com.piggymetrics.account.domain.Saving;
import com.piggymetrics.account.domain.TimePeriod;
import com.piggymetrics.account.domain.User;
import com.piggymetrics.account.repository.AccountRepository;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.dao.DataAccessResourceFailureException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias de AccountServiceImpl (sección 2.3 y 5.3 del informe).
 *
 * <p>Se ejecuta la clase real; AccountRepository, AuthServiceClient y StatisticsServiceClient son
 * mocks de Mockito. No se levanta Spring, MongoDB ni otros servicios.
 *
 * <p>Casos AS-01 a AS-06 del diseño del grupo. Los casos de hallazgos están en AccountServiceImplFindingsTest.
 *
 * <p>Reloj: AccountServiceImpl usa new Date() directamente, así que lastSeen se verifica dentro de la
 * ventana [antes, después] de la llamada y no contra un valor exacto.
 */
@RunWith(MockitoJUnitRunner.StrictStubs.class)
public class AccountServiceImplUnitTest {

	private static final Date OLD_LAST_SEEN = Date.from(Instant.parse("2020-01-01T00:00:00Z"));

	@InjectMocks
	private AccountServiceImpl service;

	@Mock
	private AccountRepository repository;

	@Mock
	private AuthServiceClient authClient;

	@Mock
	private StatisticsServiceClient statisticsClient;

	// ------------------------------------------------------------------ casos del diseño (AS-01 a AS-06)

	@Test
	@TestCaseId("AS-01")
	public void findByNameReturnsTheAccountFromTheRepository() {
		Account ana = account("ana");
		when(repository.findByName("ana")).thenReturn(ana);

		Account found = service.findByName("ana");

		assertThat(found).isSameAs(ana);
		verify(repository).findByName("ana");
		verifyNoMoreInteractions(repository);
		verifyZeroInteractions(authClient, statisticsClient);
	}

	@Test
	@TestCaseId("AS-02")
	public void findByNameWithEmptyNameFailsWithoutQueryingTheRepository() {
		assertThatThrownBy(() -> service.findByName("")).isInstanceOf(IllegalArgumentException.class);

		verifyZeroInteractions(repository, authClient, statisticsClient);
	}

	@Test
	@TestCaseId("AS-03")
	public void createSavesNewAccountWithDefaultSavingAndCreatesTheUser() {
		User user = user("ana");
		when(repository.findByName("ana")).thenReturn(null);
		long before = System.currentTimeMillis();

		Account created = service.create(user);

		long after = System.currentTimeMillis();
		assertThat(created.getName()).isEqualTo("ana");
		assertThat(created.getLastSeen().getTime()).isBetween(before, after);
		Saving saving = created.getSaving();
		assertThat(saving.getAmount()).isEqualByComparingTo("0");
		assertThat(saving.getInterest()).isEqualByComparingTo("0");
		assertThat(saving.getCurrency()).isEqualTo(Currency.USD);
		assertThat(saving.getDeposit()).isFalse();
		assertThat(saving.getCapitalization()).isFalse();

		ArgumentCaptor<Account> saved = ArgumentCaptor.forClass(Account.class);
		InOrder order = inOrder(repository, authClient);
		order.verify(repository).findByName("ana");
		order.verify(authClient).createUser(user);
		order.verify(repository).save(saved.capture());
		assertThat(saved.getValue()).isSameAs(created);
		verifyNoMoreInteractions(repository, authClient);
		verifyZeroInteractions(statisticsClient);
	}

	@Test
	@TestCaseId("AS-04")
	public void createFailsWhenTheAccountAlreadyExists() {
		when(repository.findByName("ana")).thenReturn(account("ana"));

		assertThatThrownBy(() -> service.create(user("ana")))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("ana");

		verify(authClient, never()).createUser(any());
		verify(repository, never()).save(any(Account.class));
		verifyZeroInteractions(statisticsClient);
	}

	@Test
	@TestCaseId("AS-05")
	public void saveChangesCopiesTheUpdatePersistsItAndUpdatesStatistics() {
		Account stored = account("ana");
		stored.setNote("nota vieja");
		stored.setLastSeen(OLD_LAST_SEEN);
		when(repository.findByName("ana")).thenReturn(stored);
		Account update = updateWithAllFields();
		long before = System.currentTimeMillis();

		service.saveChanges("ana", update);

		long after = System.currentTimeMillis();
		assertThat(stored.getNote()).isEqualTo("nota nueva");
		assertThat(stored.getIncomes()).isSameAs(update.getIncomes());
		assertThat(stored.getExpenses()).isSameAs(update.getExpenses());
		assertThat(stored.getSaving()).isSameAs(update.getSaving());
		assertThat(stored.getLastSeen().getTime()).isBetween(before, after);

		InOrder order = inOrder(repository, statisticsClient);
		order.verify(repository).findByName("ana");
		order.verify(repository).save(stored);
		order.verify(statisticsClient).updateStatistics("ana", stored);
		verifyNoMoreInteractions(repository, statisticsClient);
		verifyZeroInteractions(authClient);
	}

	@Test
	@TestCaseId("AS-06")
	public void saveChangesFailsWhenTheAccountDoesNotExist() {
		when(repository.findByName("ana")).thenReturn(null);

		assertThatThrownBy(() -> service.saveChanges("ana", updateWithAllFields()))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("ana");

		verify(repository, never()).save(any(Account.class));
		verifyZeroInteractions(statisticsClient, authClient);
	}

	// ------------------------------------------------------------------ datos de prueba

	private static Account account(String name) {
		Account account = new Account();
		account.setName(name);
		return account;
	}

	private static User user(String username) {
		User user = new User();
		user.setUsername(username);
		user.setPassword("secreto123");
		return user;
	}

	private static Account updateWithAllFields() {
		Saving saving = new Saving();
		saving.setAmount(new BigDecimal("1500"));
		saving.setCurrency(Currency.EUR);
		saving.setInterest(new BigDecimal("3.32"));
		saving.setDeposit(true);
		saving.setCapitalization(true);

		List<Item> incomes = new ArrayList<>(Collections.singletonList(
				item("Salary", "9100", TimePeriod.MONTH, "wallet")));
		List<Item> expenses = new ArrayList<>(Collections.singletonList(
				item("Grocery", "10", TimePeriod.DAY, "meal")));

		Account update = new Account();
		update.setNote("nota nueva");
		update.setIncomes(incomes);
		update.setExpenses(expenses);
		update.setSaving(saving);
		return update;
	}

	private static Item item(String title, String amount, TimePeriod period, String icon) {
		Item item = new Item();
		item.setTitle(title);
		item.setAmount(new BigDecimal(amount));
		item.setCurrency(Currency.USD);
		item.setPeriod(period);
		item.setIcon(icon);
		return item;
	}
}
