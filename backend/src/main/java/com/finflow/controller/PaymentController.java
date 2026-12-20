package com.finflow.controller;

import com.finflow.dto.PaymentDtos.*;
import com.finflow.service.PaymentService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class PaymentController {
    private final PaymentService payments;
    private final com.finflow.service.AuthRateLimit limits;
    public PaymentController(PaymentService payments,com.finflow.service.AuthRateLimit limits){this.payments=payments;this.limits=limits;}
    private long owner(Jwt jwt){return Long.parseLong(jwt.getSubject());}
    private long writeOwner(Jwt jwt){long owner=owner(jwt);limits.check("tracked-payment-write",Long.toString(owner),60);return owner;}
    @GetMapping("/recurring") public List<Recurring> list(@AuthenticationPrincipal Jwt jwt){payments.process(owner(jwt));return payments.list(owner(jwt));}
    @GetMapping("/recurring/{id}") public Recurring get(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){return payments.get(owner(jwt),id);}
    @PostMapping("/recurring") @ResponseStatus(HttpStatus.CREATED) public Recurring create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody RecurringInput input){return payments.create(writeOwner(jwt),input);}
    @PutMapping("/recurring/{id}") public Recurring update(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@Valid @RequestBody RecurringInput input){return payments.update(writeOwner(jwt),id,input);}
    @DeleteMapping("/recurring/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){payments.end(writeOwner(jwt),id,true);}
    @PostMapping("/recurring/{id}/pause") @ResponseStatus(HttpStatus.NO_CONTENT) public void pause(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){payments.pause(writeOwner(jwt),id);}
    @PostMapping("/recurring/{id}/resume") @ResponseStatus(HttpStatus.NO_CONTENT) public void resume(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){payments.resume(writeOwner(jwt),id);}
    @PostMapping("/recurring/{id}/end") @ResponseStatus(HttpStatus.NO_CONTENT) public void end(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){payments.end(writeOwner(jwt),id,false);}
    @GetMapping("/recurring/upcoming") public List<Occurrence> upcoming(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="30") int days){return payments.upcoming(owner(jwt),days);}
    @GetMapping("/recurring/suggestions") public List<Suggestion> suggestions(@AuthenticationPrincipal Jwt jwt){return payments.suggestions(owner(jwt));}
    @GetMapping("/loans") public List<Loan> loans(@AuthenticationPrincipal Jwt jwt){payments.process(owner(jwt));return payments.loans(owner(jwt));}
    @PostMapping("/loans/preview") public LoanPreview preview(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody LoanInput input){limits.check("loan-preview",Long.toString(owner(jwt)),120);return payments.previewLoan(input);}
    @PostMapping("/loans") @ResponseStatus(HttpStatus.CREATED) public Loan createLoan(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody LoanInput input){return payments.createLoan(writeOwner(jwt),input);}
    @GetMapping("/loans/{id}/schedule") public List<Installment> schedule(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){return payments.schedule(owner(jwt),id);}
    @GetMapping("/loans/{id}/prepayments") public List<PrepaymentEntry> prepayments(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){return payments.prepayments(owner(jwt),id);}
    @PostMapping("/loans/{id}/prepayment") public Loan prepay(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@Valid @RequestBody Prepayment input){return payments.prepay(writeOwner(jwt),id,input);}
    @PostMapping("/occurrences/{id}/mark-paid") public Occurrence paid(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@Valid @RequestBody(required=false) MarkPaid input){return payments.markPaid(writeOwner(jwt),id,input==null?null:input.actualPaise());}
    @PostMapping("/occurrences/{id}/skip") @ResponseStatus(HttpStatus.NO_CONTENT) public void skip(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){payments.skip(writeOwner(jwt),id);}
}
