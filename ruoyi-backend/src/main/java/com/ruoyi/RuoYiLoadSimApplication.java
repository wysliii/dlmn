package com.ruoyi;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 若依 (RuoYi-Vue) 电力负荷聚合与 8760 小时高级时序模拟系统启动程序
 */
@SpringBootApplication
@MapperScan({"com.ruoyi.loadsim.mapper", "com.ruoyi.system.mapper"})
public class RuoYiLoadSimApplication {
    public static void main(String[] args) {
        SpringApplication.run(RuoYiLoadSimApplication.class, args);
        System.out.println("=========================================================================");
        System.out.println("  RuoYi-LoadSim 电力负荷汇聚与 8760 小时高级时序模拟系统启动成功!  ");
        System.out.println("=========================================================================");
    }
}
