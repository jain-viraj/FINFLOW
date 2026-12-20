package com.finflow.service.statement;

import java.io.*;
import java.math.BigDecimal;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Component;

@Component
public class PdfStatementParser implements StatementParser {
    public boolean supports(FileType type, StatementLayout layout) { return type == FileType.PDF; }
    public ParseResult parse(InputStream in, ParseContext context) {
        try (var document = Loader.loadPDF(in.readAllBytes())) {
            if (document.isEncrypted()) throw failure("PASSWORD_PROTECTED_PDF", "Remove the password and upload again.");
            if (document.getNumberOfPages() > context.maxPages()) throw failure("FILE_TOO_LARGE", "Too many PDF pages.");
            var stripper = new TableStripper();
            String text = stripper.getText(document);
            if (text.isBlank()) throw failure("SCANNED_PDF", "This looks like a scanned PDF; please download the text-based statement from your bank.");
            var rows = stripper.rows;
            if (rows.size() < 2) throw failure("UNKNOWN_LAYOUT", "Could not identify the statement table.");
            if (rows.size() > context.maxRows()) throw failure("FILE_TOO_LARGE", "Too many PDF rows.");
            BigDecimal previous = null;
            for (int i=1;i<rows.size();i++) {
                var row = rows.get(i);
                try {
                    BigDecimal debit=money(row.get(4)), credit=money(row.get(5)), balance=money(row.get(6));
                    if (debit.signum()<0 || credit.signum()<0 || (debit.signum()>0)==(credit.signum()>0)
                            || row.get(6).isBlank() || (previous!=null && previous.subtract(debit).add(credit).compareTo(balance)!=0))
                        throw new IllegalArgumentException();
                    previous=balance;
                } catch (RuntimeException invalid) { throw failure("BALANCE_MISMATCH","Check amounts and running balance on transaction row "+i+"."); }
            }
            return new ParseResult(rows,List.of("Verify this PDF import. Running balances were checked between extracted transactions."));
        } catch (InvalidPasswordException locked) {
            throw failure("PASSWORD_PROTECTED_PDF", "Remove the password and upload again.");
        } catch (IOException invalid) { throw failure("UNKNOWN_LAYOUT", "Could not read PDF."); }
    }
    private static BigDecimal money(String value) {
        if(value.isBlank()||value.equals("-"))return BigDecimal.ZERO;
        return new BigDecimal(value.replace(",","").replaceAll("\\s","")).setScale(2,java.math.RoundingMode.UNNECESSARY);
    }
    private static StatementParseException failure(String code,String message){return new StatementParseException(code,message);}

    private static class TableStripper extends PDFTextStripper {
        private final List<List<String>> rows=new ArrayList<>();
        private final List<TextPosition> line=new ArrayList<>();
        private float y=Float.NaN;
        private float[] starts;
        private boolean active;
        private String pendingDescription = "";
        private float lastTransactionY = Float.NaN;
        TableStripper() throws IOException { setSortByPosition(true); }
        @Override protected void writeString(String text,List<TextPosition> positions) throws IOException { super.writeString(text,positions);
            for(var p:positions){
                if(!Float.isNaN(y)&&Math.abs(y-p.getYDirAdj())>2){flushLine();}
                y=p.getYDirAdj();line.add(p);
            }
        }
        @Override protected void endPage(org.apache.pdfbox.pdmodel.PDPage page)throws IOException{
            flushLine();super.endPage(page);y=Float.NaN;active=false;lastTransactionY=Float.NaN;
        }
        private void flushLine(){
            if(line.isEmpty())return;
            line.sort(Comparator.comparingDouble(TextPosition::getXDirAdj));
            String plain=line.stream().map(TextPosition::getUnicode).reduce("",String::concat);
            String compact=plain.toLowerCase(Locale.ROOT).replaceAll("\\s","");
            if(compact.contains("transactiondate")&&compact.contains("valuedate")&&compact.contains("withdrawals")&&compact.contains("deposits")){
                // YES Bank header is centered within its respective columns.
                if (compact.contains("chequeno") && compact.contains("description")) {
                    starts = new float[]{0, 120, 220, 395, 590, 648, 684};
                    active = true;
                    if (rows.isEmpty()) rows.add(List.of("Transaction Date","Value Date","Reference","Description","Withdrawals","Deposits","Balance"));
                }
            }else if(active&&starts!=null){
                if(compact.contains("totalwithdrawals")||compact.contains("closingbalance")||compact.contains("openingbalance")){active=false;lastTransactionY=Float.NaN;line.clear();return;}
                var columns=new ArrayList<StringBuilder>();for(int i=0;i<7;i++)columns.add(new StringBuilder());
                float last=-100;int prior=-1;
                for(var p:line){int col=0;while(col<6&&p.getXDirAdj()>=starts[col+1])col++;var target=columns.get(col);
                    if(col==prior&&p.getXDirAdj()-last>2.5&&target.length()>0)target.append(' ');
                    target.append(p.getUnicode());last=p.getXDirAdj()+p.getWidthDirAdj();prior=col;}
                var values=new ArrayList<>(columns.stream().map(v->v.toString().strip()).toList());
                if(values.get(4).equals("/")){values.set(3,values.get(3)+"/");values.set(4,"");}
                if(values.get(0).matches("\\d{1,2}[-/ ](?:\\d{1,2}|[A-Za-z]{3})[-/ ]\\d{2,4}|\\d{4}-\\d{2}-\\d{2}")){ if(!pendingDescription.isBlank()){values.set(3,pendingDescription+" "+values.get(3));pendingDescription="";} rows.add(values); lastTransactionY=y; }
                else if(!values.get(3).isBlank()&&values.get(0).isBlank()&&values.subList(4,7).stream().allMatch(String::isBlank)){
                    if (rows.size()>1 && !Float.isNaN(lastTransactionY) && y-lastTransactionY<=11) { var prev=rows.getLast();prev.set(3,(prev.get(3)+" "+values.get(3)).strip()); } else pendingDescription=(pendingDescription+" "+values.get(3)).strip();
                }
            }
            line.clear();
        }
    }
}
