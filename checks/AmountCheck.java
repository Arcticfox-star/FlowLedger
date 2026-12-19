package dev.flowledger;
public class AmountCheck {
    public static void main(String[] args){
        String[] inputs={"0.01","18.9","100","99999999.99","0","1.001","-4","1e2","","123456789"};
        long[] expect={1,1890,10000,9999999999L,0,0,0,0,0,0};
        for(int i=0;i<inputs.length;i++)
            if(Amount.parse(inputs[i],false)!=expect[i] || Amount.parse(inputs[i],true)!=-expect[i])
                throw new AssertionError(inputs[i]);
        String[][] cases={{".5","0.5"},{"00017","17"},{"1..345","1.34"},{"⌫⌫",""},
            {"123456789.99","12345678.99"},{"1.20⌫5","1.25"},{"0.01","0.01"},{"1-2","12"}};
        for(String[] c:cases){
            String amount="";
            for(char key:c[0].toCharArray())amount=Amount.press(amount,key);
            if(!amount.equals(c[1]))throw new AssertionError(c[0]);
        }
        System.out.println("20 amount + 8 keypad checks passed");
    }
}
