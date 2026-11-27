package com.example.ledger.controller.web;

import com.example.ledger.config.LedgerProperties;
import com.example.ledger.dto.ExchangeRateResponse;
import com.example.ledger.service.ExchangeRateService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;

@Controller
@RequestMapping("/web/rates")
public class RateWebController {

    private final ExchangeRateService rates;
    private final LedgerProperties props;

    public RateWebController(ExchangeRateService rates, LedgerProperties props) {
        this.rates = rates;
        this.props = props;
    }

    @GetMapping
    public String page(Model model) {
        model.addAttribute("rates", rates.list().stream().map(ExchangeRateResponse::from).toList());
        model.addAttribute("currencies", props.supportedCurrencies());
        return "rates";
    }

    @PostMapping
    public String add(@RequestParam String baseCurrency, @RequestParam String quoteCurrency,
                      @RequestParam BigDecimal rate, RedirectAttributes redirect) {
        try {
            rates.setRate(baseCurrency, quoteCurrency, rate);
            redirect.addFlashAttribute("success", "Rate saved: 1 " + baseCurrency + " = " + rate.toPlainString() + " " + quoteCurrency);
        } catch (RuntimeException e) {
            redirect.addFlashAttribute("error", "Rate not saved: " + e.getMessage());
        }
        return "redirect:/web/rates";
    }
}
