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
 * Pruebas de caracterización de AccountServiceImpl que respaldan los hallazgos (AS-Hxx).
 *
 * <p>Se ejecuta la clase real; AccountRepository, AuthServiceClient y StatisticsServiceClient son
 * mocks de Mockito. No se levanta Spring, MongoDB ni otros servicios.
 *
 * <p>Documentan el comportamiento ACTUAL, no necesariamente el deseado: si se corrige un defecto,
 * la prueba correspondiente debe cambiar junto con el código.
 *
 * <p>Reloj: AccountServiceImpl usa new Date() directamente, así que lastSeen se verifica dentro de la
 * ventana [antes, después] de la llamada y no contra un valor exacto.
 */
@RunWith(MockitoJUnitRunner.StrictStubs.class)
public class AccountServiceImplFindingsTest {

	private static final Date OLD_LAST_SEEN = Date.from(Instant.parse("2020-01-01T00:00:00Z"));

	@InjectMocks
	private AccountServiceImpl service;

	@Mock
	private AccountRepository repository;

	@Mock
	private AuthServiceClient authClient;

	@Mock
	private StatisticsServiceClient statisticsClient;

	// ------------------------------------------------------------------ casos que respaldan los hallazgos

	@Test
	@TestCaseId("AS-H01")
	public void findByNameOfValidButMissingNameReturnsNull() {
		when(repository.findByName("ana")).thenReturn(null);

		assertThat(service.findByName("ana")).isNull();
	}

	@Test
	@TestCaseId("AS-H02")
	public void findByNameRejectsNullButAcceptsBlankNames() {
		assertThatThrownBy(() -> service.findByName(null)).isInstanceOf(IllegalArgumentException.class);

		// Assert.hasLength (no hasText): un nombre de solo espacios pasa la validación y llega al repositorio.
		when(repository.findByName("   ")).thenReturn(null);
		assertThat(service.findByName("   ")).isNull();
		verify(repository).findByName("   ");
	}

	@Test
	@TestCaseId("AS-H03")
	public void createWithNullUsernameDoesNotFailAndSavesAccountWithoutName() {
		User user = user(null);
		when(repository.findByName(null)).thenReturn(null);

		Account created = service.create(user);

		assertThat(created.getName()).isNull();
		verify(authClient).createUser(user);
		verify(repository).save(created);
	}

	@Test
	@TestCaseId("AS-H04")
	public void createLeavesAnOrphanUserWhenSavingTheAccountFails() {
		User user = user("ana");
		when(repository.findByName("ana")).thenReturn(null);
		when(repository.save(any(Account.class))).thenThrow(new DataAccessResourceFailureException("MongoDB caído"));

		assertThatThrownBy(() -> service.create(user)).isInstanceOf(DataAccessResourceFailureException.class);

		verify(authClient).createUser(user);   // el usuario ya se creó en auth-service y no se deshace
	}

	@Test
	@TestCaseId("AS-H05")
	public void createDoesNotSaveTheAccountWhenAuthServiceFails() {
		User user = user("ana");
		when(repository.findByName("ana")).thenReturn(null);
		doThrow(new RuntimeException("auth-service no responde")).when(authClient).createUser(user);

		assertThatThrownBy(() -> service.create(user)).hasMessageContaining("auth-service");

		verify(repository, never()).save(any(Account.class));
	}

	@Test
	@TestCaseId("AS-H06")
	public void saveChangesPersistsEvenIfStatisticsUpdateFails() {
		Account stored = account("ana");
		when(repository.findByName("ana")).thenReturn(stored);
		doThrow(new RuntimeException("statistics-service no responde"))
				.when(statisticsClient).updateStatistics(anyString(), any(Account.class));

		assertThatThrownBy(() -> service.saveChanges("ana", updateWithAllFields()))
				.hasMessageContaining("statistics-service");

		verify(repository).save(stored);       // los cambios ya quedaron guardados aunque la llamada falle
	}

	@Test
	@TestCaseId("AS-H07")
	public void saveChangesWithNullUpdateFailsWithNullPointerException() {
		when(repository.findByName("ana")).thenReturn(account("ana"));

		assertThatThrownBy(() -> service.saveChanges("ana", null)).isInstanceOf(NullPointerException.class);

		verify(repository, never()).save(any(Account.class));
		verifyZeroInteractions(statisticsClient);
	}

	@Test
	@TestCaseId("AS-H08")
	public void saveChangesIgnoresNameAndLastSeenSentInTheUpdate() {
		Account stored = account("ana");
		when(repository.findByName("ana")).thenReturn(stored);
		Account update = updateWithAllFields();
		update.setName("mallory");
		update.setLastSeen(OLD_LAST_SEEN);

		service.saveChanges("ana", update);

		assertThat(stored.getName()).isEqualTo("ana");
		assertThat(stored.getLastSeen()).isAfter(OLD_LAST_SEEN);
		verify(statisticsClient).updateStatistics("ana", stored);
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
